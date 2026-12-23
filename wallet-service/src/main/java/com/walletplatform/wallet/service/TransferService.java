package com.walletplatform.wallet.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.walletplatform.wallet.domain.LedgerEntry;
import com.walletplatform.wallet.domain.Transaction;
import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.dto.TopUpRequest;
import com.walletplatform.wallet.dto.TransferRequest;
import com.walletplatform.wallet.dto.TransferResponse;
import com.walletplatform.wallet.enums.EntryType;
import com.walletplatform.wallet.enums.TransactionType;
import com.walletplatform.wallet.exception.IdempotencyKeyReuseException;
import com.walletplatform.wallet.exception.InvalidTransferException;
import com.walletplatform.wallet.exception.WalletNotFoundException;
import com.walletplatform.wallet.repo.LedgerEntryRepository;
import com.walletplatform.wallet.repo.TransactionRepository;
import com.walletplatform.wallet.repo.WalletRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    private final WalletService walletService;
    private final WalletRepository wallets;
    private final TransactionRepository transactions;
    private final LedgerEntryRepository ledger;
    private final TransactionTemplate tx;
    private final OutboxService outbox;

    @PersistenceContext
    private EntityManager em;

    public TransferService(WalletService walletService, WalletRepository wallets,
            TransactionRepository transactions, LedgerEntryRepository ledger,
            TransactionTemplate tx, OutboxService outbox) {
        this.walletService = walletService;
        this.wallets = wallets;
        this.transactions = transactions;
        this.ledger = ledger;
        this.tx = tx;
        this.outbox = outbox;
    }

    /** Sends money from the caller's wallet to another wallet. */
    public TransferResponse transfer(Long userId, String idempotencyKey, TransferRequest request) {
        Wallet sender = walletService.getOrCreate(userId);
        return run(sender.getId(), request.toWalletId(), request.amount(),
                idempotencyKey, TransactionType.TRANSFER);
    }

    /**
     * Adds money to the caller's wallet by debiting the system funding wallet.
     * This stands in for a real payment gateway and is for development and demos.
     */
    public TransferResponse topUp(Long userId, String idempotencyKey, TopUpRequest request) {
        Wallet funding = wallets.findBySystemAccountTrue()
                .orElseThrow(() -> new IllegalStateException("Funding wallet is missing"));
        Wallet target = walletService.getOrCreate(userId);
        // Every top-up has the funding wallet as sender, so the key must be scoped to
        // the user.
        String scopedKey = "topup:" + userId + ":" + idempotencyKey;
        return run(funding.getId(), target.getId(), request.amount(), scopedKey, TransactionType.TOPUP);
    }

    // ------------------------------------------------------------------ core

    private TransferResponse run(Long fromId, Long toId, BigDecimal amount, String key, TransactionType type) {
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidTransferException("Amount must be greater than zero");
        }
        if (amount.scale() > 2) {
            throw new InvalidTransferException("Amount cannot have more than 2 decimal places");
        }
        String hash = requestHash(type, toId, amount);

        try {
            return tx.execute(status -> execute(fromId, toId, amount, key, type, hash));
        } catch (DataIntegrityViolationException race) {
            // Safety net: the database's unique key rejected a duplicate that slipped past
            // the checks.
            // The original has committed by now, so return its result.
            log.debug("Duplicate idempotency key caught by the database");
            return tx.execute(status -> replay(fromId, key, hash).orElseThrow(() -> race));
        }
    }

    private TransferResponse execute(Long fromId, Long toId, BigDecimal amount,
            String key, TransactionType type, String hash) {

        if (fromId.equals(toId)) {
            throw new InvalidTransferException("You cannot send money to your own wallet");
        }

        // 1. Lock both wallets, lowest id first (the query orders by id).
        Map<Long, Wallet> locked = wallets.findAllByIdForUpdate(List.of(fromId, toId)).stream()
                .collect(Collectors.toMap(Wallet::getId, Function.identity()));
        Wallet from = locked.get(fromId);
        Wallet to = locked.get(toId);
        if (from == null) {
            throw new WalletNotFoundException("Sender wallet not found");
        }
        // The funding wallet is treated as nonexistent for receivers, so ids cannot be
        // probed.
        if (to == null || (type == TransactionType.TRANSFER && to.isSystemAccount())) {
            throw new WalletNotFoundException("Receiver wallet not found");
        }

        // 2. Retry of a request that already completed? Return the original result.
        Optional<TransferResponse> previous = replay(fromId, key, hash);
        if (previous.isPresent()) {
            log.info("Idempotent replay: txnId={}", previous.get().transactionId());
            return previous.get();
        }

        // 3. Business rules.
        if (!from.isActive()) {
            throw new InvalidTransferException("Your wallet is not active");
        }
        if (!to.isActive()) {
            throw new InvalidTransferException("Receiver wallet is not active");
        }
        if (!from.getCurrency().equals(to.getCurrency())) {
            throw new InvalidTransferException("Currency mismatch");
        }

        // 4. Move the money. debit() throws InsufficientFundsException on overdraft,
        // before anything is written, and the transaction rolls back.
        from.debit(amount);
        to.credit(amount);

        // 5. Record it: the transaction row, then one DEBIT and one CREDIT ledger
        // entry.
        Transaction txn = transactions.saveAndFlush(new Transaction(key, fromId, toId, amount, type, hash));
        em.refresh(txn); // reads created_at, which the database fills in
        ledger.save(new LedgerEntry(txn.getId(), fromId, EntryType.DEBIT, amount, from.getBalance()));
        ledger.save(new LedgerEntry(txn.getId(), toId, EntryType.CREDIT, amount, to.getBalance()));

        outbox.recordTransferCompleted(txn, from, to); // same transaction as the money movement

        log.info("Transfer completed: txnId={}, type={}, fromWalletId={}, toWalletId={}",
                txn.getId(), type, fromId, toId);

        // The response always shows the caller's own balance: the receiver for a
        // top-up, the sender otherwise.
        BigDecimal callerBalance = (type == TransactionType.TOPUP) ? to.getBalance() : from.getBalance();
        return TransferResponse.from(txn, callerBalance);
    }

    /**
     * Finds an earlier transaction with the same sender and key, and checks it was
     * the same request.
     */
    private Optional<TransferResponse> replay(Long fromId, String key, String hash) {
        return transactions.findByFromWalletIdAndIdempotencyKey(fromId, key).map(existing -> {
            if (!hash.equals(existing.getRequestHash())) {
                throw new IdempotencyKeyReuseException();
            }
            EntryType callerSide = (existing.getType() == TransactionType.TOPUP) ? EntryType.CREDIT : EntryType.DEBIT;
            BigDecimal balanceAfter = ledger.findByTransactionId(existing.getId()).stream()
                    .filter(entry -> entry.getEntryType() == callerSide)
                    .findFirst()
                    .map(LedgerEntry::getBalanceAfter)
                    .orElseThrow(() -> new IllegalStateException("Ledger entry missing for transaction"));
            return TransferResponse.from(existing, balanceAfter);
        });
    }

    /**
     * SHA-256 of the parts that define a request. The same key with different parts
     * is rejected.
     */
    private static String requestHash(TransactionType type, Long toId, BigDecimal amount) {
        String canonical = type + "|" + toId + "|" + amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}