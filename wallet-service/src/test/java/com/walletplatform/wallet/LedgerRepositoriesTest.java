package com.walletplatform.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.walletplatform.wallet.domain.EntryType;
import com.walletplatform.wallet.domain.LedgerEntry;
import com.walletplatform.wallet.domain.LedgerEntryRepository;
import com.walletplatform.wallet.domain.Transaction;
import com.walletplatform.wallet.domain.TransactionRepository;
import com.walletplatform.wallet.domain.TransactionStatus;
import com.walletplatform.wallet.domain.TransactionType;
import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.domain.WalletRepository;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class LedgerRepositoriesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    private static final AtomicLong USER_IDS = new AtomicLong(5000);

    @Autowired
    WalletRepository wallets;

    @Autowired
    TransactionRepository transactions;

    @Autowired
    LedgerEntryRepository ledger;

    @Autowired
    EntityManager em;

    private Wallet newWallet() {
        return wallets.saveAndFlush(new Wallet(USER_IDS.incrementAndGet()));
    }

    private static Transaction transfer(Wallet from, Wallet to, String key, String amount) {
        return new Transaction(key, from.getId(), to.getId(), new BigDecimal(amount),
                TransactionType.TRANSFER, "hash");
    }

    @Test
    @DisplayName("The funding wallet is found by its flag, not by id")
    void fundingWalletIsFoundByFlag() {
        Wallet funding = wallets.findBySystemAccountTrue().orElseThrow();

        assertThat(funding.getUserId()).isEqualTo(0L);
        assertThat(funding.isSystemAccount()).isTrue();
    }

    @Test
    @DisplayName("A saved transaction is found by sender wallet and idempotency key")
    void transactionIsFoundByWalletAndKey() {
        Wallet a = newWallet();
        Wallet b = newWallet();
        transactions.saveAndFlush(transfer(a, b, "key-1", "25.00"));
        em.clear(); // forget the cached copy, so the next read really goes to the database

        Transaction found = transactions.findByFromWalletIdAndIdempotencyKey(a.getId(), "key-1").orElseThrow();

        assertThat(found.getAmount()).isEqualByComparingTo("25.00");
        assertThat(found.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(found.getType()).isEqualTo(TransactionType.TRANSFER);
        assertThat(found.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("The same key from the same wallet is rejected by the database")
    void duplicateKeyFromSameWalletIsRejected() {
        Wallet a = newWallet();
        Wallet b = newWallet();
        transactions.saveAndFlush(transfer(a, b, "key-1", "25.00"));

        assertThatThrownBy(() -> transactions.saveAndFlush(transfer(a, b, "key-1", "25.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Different wallets may use the same key")
    void sameKeyFromDifferentWalletsIsAllowed() {
        Wallet a = newWallet();
        Wallet b = newWallet();
        Wallet c = newWallet();

        transactions.saveAndFlush(transfer(a, c, "shared-key", "10.00"));
        transactions.saveAndFlush(transfer(b, c, "shared-key", "10.00"));

        assertThat(transactions.findByFromWalletIdAndIdempotencyKey(a.getId(), "shared-key")).isPresent();
        assertThat(transactions.findByFromWalletIdAndIdempotencyKey(b.getId(), "shared-key")).isPresent();
    }

    @Test
    @DisplayName("Ledger entries are found by transaction")
    void ledgerEntriesAreFoundByTransaction() {
        Wallet a = newWallet();
        Wallet b = newWallet();
        Transaction txn = transactions.saveAndFlush(transfer(a, b, "key-1", "40.00"));

        ledger.save(new LedgerEntry(txn.getId(), a.getId(), EntryType.DEBIT,
                new BigDecimal("40.00"), new BigDecimal("60.00")));
        ledger.saveAndFlush(new LedgerEntry(txn.getId(), b.getId(), EntryType.CREDIT,
                new BigDecimal("40.00"), new BigDecimal("40.00")));

        List<LedgerEntry> entries = ledger.findByTransactionId(txn.getId());

        assertThat(entries).hasSize(2);
        assertThat(entries).extracting(LedgerEntry::getEntryType)
                .containsExactlyInAnyOrder(EntryType.DEBIT, EntryType.CREDIT);
    }

    @Test
    @DisplayName("The lock query returns wallets in ascending id order")
    void lockQueryReturnsWalletsInIdOrder() {
        Wallet first = newWallet();
        newWallet();
        Wallet third = newWallet();

        // ask for them in the "wrong" order on purpose
        List<Wallet> locked = wallets.findAllByIdForUpdate(List.of(third.getId(), first.getId()));

        assertThat(locked).extracting(Wallet::getId).containsExactly(first.getId(), third.getId());
    }
}