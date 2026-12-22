package com.walletplatform.wallet.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.walletplatform.wallet.domain.LedgerEntry;
import com.walletplatform.wallet.domain.Transaction;
import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.dto.StatementEntry;
import com.walletplatform.wallet.dto.StatementPage;
import com.walletplatform.wallet.enums.EntryType;
import com.walletplatform.wallet.enums.TransactionType;
import com.walletplatform.wallet.repo.LedgerEntryRepository;
import com.walletplatform.wallet.repo.TransactionRepository;
import com.walletplatform.wallet.repo.WalletRepository;

@Service
public class StatementService {

    private final WalletRepository wallets;
    private final LedgerEntryRepository ledger;
    private final TransactionRepository transactions;

    public StatementService(WalletRepository wallets, LedgerEntryRepository ledger,
            TransactionRepository transactions) {
        this.wallets = wallets;
        this.ledger = ledger;
        this.transactions = transactions;
    }

    @Transactional(readOnly = true)
    public StatementPage statement(Long userId, int page, int size) {
        Optional<Wallet> wallet = wallets.findByUserId(userId);
        if (wallet.isEmpty()) {
            return new StatementPage(List.of(), page, size, 0, 0);
        }

        // Newest first. Ordered by id: ids follow the order balances actually changed.
        Page<LedgerEntry> entries = ledger.findByWalletId(
                wallet.get().getId(), PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")));

        // One extra query for the whole page, not one per row.
        Set<Long> transactionIds = entries.stream()
                .map(LedgerEntry::getTransactionId)
                .collect(Collectors.toSet());
        Map<Long, Transaction> byId = transactions.findAllById(transactionIds).stream()
                .collect(Collectors.toMap(Transaction::getId, Function.identity()));

        List<StatementEntry> items = entries.stream()
                .map(entry -> toItem(entry, byId.get(entry.getTransactionId())))
                .toList();

        return new StatementPage(items, page, size, entries.getTotalElements(), entries.getTotalPages());
    }

    private static StatementEntry toItem(LedgerEntry entry, Transaction txn) {
        // The other side of a transfer. A top-up's other side is the funding wallet, which is never exposed.
        Long counterparty = null;
        if (txn.getType() == TransactionType.TRANSFER) {
            counterparty = (entry.getEntryType() == EntryType.DEBIT) ? txn.getToWalletId() : txn.getFromWalletId();
        }
        return new StatementEntry(txn.getId(), txn.getType().name(), entry.getEntryType().name(),
                entry.getAmount(), entry.getBalanceAfter(), counterparty, entry.getCreatedAt());
    }
}