package com.walletplatform.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.walletplatform.wallet.domain.LedgerEntry;
import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.dto.TopUpRequest;
import com.walletplatform.wallet.dto.TransferRequest;
import com.walletplatform.wallet.dto.TransferResponse;
import com.walletplatform.wallet.enums.EntryType;
import com.walletplatform.wallet.exception.IdempotencyKeyReuseException;
import com.walletplatform.wallet.exception.InsufficientFundsException;
import com.walletplatform.wallet.exception.InvalidTransferException;
import com.walletplatform.wallet.exception.WalletNotFoundException;
import com.walletplatform.wallet.repo.LedgerEntryRepository;
import com.walletplatform.wallet.repo.TransactionRepository;
import com.walletplatform.wallet.repo.WalletRepository;

import com.jayway.jsonpath.JsonPath;
import com.walletplatform.wallet.domain.OutboxEvent;
import com.walletplatform.wallet.repo.OutboxEventRepository;

@SpringBootTest
@Testcontainers
class TransferServiceTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    private static final AtomicLong USER_IDS = new AtomicLong(20000);

    @Autowired
    TransferService transfers;

    @Autowired
    WalletService walletService;

    @Autowired
    WalletRepository wallets;

    @Autowired
    TransactionRepository transactions;

    @Autowired
    LedgerEntryRepository ledger;

    @Autowired
    OutboxEventRepository outbox;

    // ---------------------------------------------------------------- helpers

    private static long newUser() {
        return USER_IDS.incrementAndGet();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private Long walletId(long userId) {
        return walletService.getOrCreate(userId).getId();
    }

    private BigDecimal balanceOf(long userId) {
        return wallets.findByUserId(userId).orElseThrow().getBalance();
    }

    private BigDecimal fundingBalance() {
        return wallets.findBySystemAccountTrue().orElseThrow().getBalance();
    }

    private void fund(long userId, String amount) {
        transfers.topUp(userId, key(), new TopUpRequest(money(amount)));
    }

    private TransferResponse send(long fromUser, long toUser, String amount, String key) {
        return transfers.transfer(fromUser, key, new TransferRequest(walletId(toUser), money(amount)));
    }

    private List<OutboxEvent> eventsFor(Long transactionId) {
        return outbox.findAll().stream()
                .filter(e -> e.getAggregateId().equals(String.valueOf(transactionId)))
                .toList();
    }

    private static <T> List<T> runTogether(List<Callable<T>> jobs) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> job : jobs) {
            futures.add(pool.submit(() -> {
                start.await(); // every thread fires at the same moment
                return job.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(60, TimeUnit.SECONDS)); // a deadlock would time out here
        }
        pool.shutdown();
        return results;
    }

    // ---------------------------------------------------------------- top-up

    @Test
    @DisplayName("Top-up credits the wallet and debits the funding wallet")
    void topUpMovesMoneyFromFundingWallet() {
        long user = newUser();
        BigDecimal fundingBefore = fundingBalance();

        TransferResponse response = transfers.topUp(user, key(), new TopUpRequest(money("100.00")));

        assertThat(balanceOf(user)).isEqualByComparingTo("100.00");
        assertThat(fundingBalance()).isEqualByComparingTo(fundingBefore.subtract(money("100.00")));
        assertThat(response.type()).isEqualTo("TOPUP");
    }

    @Test
    @DisplayName("Two users can top up with the same Idempotency-Key")
    void topUpKeysAreScopedPerUser() {
        long first = newUser();
        long second = newUser();

        transfers.topUp(first, "same-key", new TopUpRequest(money("10.00")));
        transfers.topUp(second, "same-key", new TopUpRequest(money("10.00")));

        assertThat(balanceOf(first)).isEqualByComparingTo("10.00");
        assertThat(balanceOf(second)).isEqualByComparingTo("10.00");
    }

    // ---------------------------------------------------------------- transfers

    @Test
    @DisplayName("A transfer moves money and writes a balanced ledger")
    void transferMovesMoneyAndWritesBalancedLedger() {
        long a = newUser();
        long b = newUser();
        fund(a, "100.00");

        TransferResponse response = send(a, b, "30.00", key());

        assertThat(balanceOf(a)).isEqualByComparingTo("70.00");
        assertThat(balanceOf(b)).isEqualByComparingTo("30.00");
        assertThat(response.balanceAfter()).isEqualByComparingTo("70.00");
        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.type()).isEqualTo("TRANSFER");
        assertThat(response.createdAt()).isNotNull();

        List<LedgerEntry> entries = ledger.findByTransactionId(response.transactionId());
        assertThat(entries).hasSize(2);
        LedgerEntry debit = entries.stream().filter(e -> e.getEntryType() == EntryType.DEBIT).findFirst().orElseThrow();
        LedgerEntry credit = entries.stream().filter(e -> e.getEntryType() == EntryType.CREDIT).findFirst()
                .orElseThrow();
        assertThat(debit.getAmount()).isEqualByComparingTo(credit.getAmount());
        assertThat(debit.getBalanceAfter()).isEqualByComparingTo("70.00");
        assertThat(credit.getBalanceAfter()).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("A top-up response shows the user's own balance, not the funding wallet's")
    void topUpResponseShowsCallersBalance() {
        long user = newUser();

        TransferResponse response = transfers.topUp(user, key(), new TopUpRequest(money("75.00")));

        assertThat(response.balanceAfter()).isEqualByComparingTo("75.00");
    }

    @Test
    @DisplayName("Insufficient funds changes nothing and records nothing")
    void insufficientFundsChangesNothing() {
        long a = newUser();
        long b = newUser();
        fund(a, "10.00");
        String key = key();

        assertThatThrownBy(() -> send(a, b, "10.01", key)).isInstanceOf(InsufficientFundsException.class);

        assertThat(balanceOf(a)).isEqualByComparingTo("10.00");
        assertThat(balanceOf(b)).isEqualByComparingTo("0");
        assertThat(transactions.findByFromWalletIdAndIdempotencyKey(walletId(a), key)).isEmpty();
    }

    @Test
    @DisplayName("Sending the exact balance is allowed")
    void exactBalanceCanBeSent() {
        long a = newUser();
        long b = newUser();
        fund(a, "25.50");

        send(a, b, "25.50", key());

        assertThat(balanceOf(a)).isEqualByComparingTo("0");
        assertThat(balanceOf(b)).isEqualByComparingTo("25.50");
    }

    @Test
    @DisplayName("You cannot send money to yourself")
    void selfTransferIsRejected() {
        long a = newUser();
        fund(a, "10.00");

        assertThatThrownBy(() -> send(a, a, "1.00", key())).isInstanceOf(InvalidTransferException.class);
        assertThat(balanceOf(a)).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("An unknown receiver wallet is rejected")
    void unknownReceiverIsRejected() {
        long a = newUser();
        fund(a, "10.00");

        assertThatThrownBy(() -> transfers.transfer(a, key(), new TransferRequest(999_999_999L, money("1.00"))))
                .isInstanceOf(WalletNotFoundException.class);
    }

    @Test
    @DisplayName("The funding wallet cannot be used as a receiver")
    void fundingWalletIsNotAValidReceiver() {
        long a = newUser();
        fund(a, "10.00");
        Long fundingId = wallets.findBySystemAccountTrue().orElseThrow().getId();

        assertThatThrownBy(() -> transfers.transfer(a, key(), new TransferRequest(fundingId, money("1.00"))))
                .isInstanceOf(WalletNotFoundException.class);
    }

    // ---------------------------------------------------------------- idempotency

    @Test
    @DisplayName("Repeating a request with the same key moves money only once")
    void sameKeyMovesMoneyOnce() {
        long a = newUser();
        long b = newUser();
        fund(a, "100.00");
        String key = key();

        TransferResponse first = send(a, b, "30.00", key);
        TransferResponse second = send(a, b, "30.00", key);

        assertThat(second.transactionId()).isEqualTo(first.transactionId());
        assertThat(balanceOf(a)).isEqualByComparingTo("70.00");
        assertThat(balanceOf(b)).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("Reusing a key for a different amount is rejected")
    void sameKeyDifferentAmountIsRejected() {
        long a = newUser();
        long b = newUser();
        fund(a, "100.00");
        String key = key();
        send(a, b, "10.00", key);

        assertThatThrownBy(() -> send(a, b, "20.00", key)).isInstanceOf(IdempotencyKeyReuseException.class);
        assertThat(balanceOf(a)).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("Different senders may use the same key")
    void sameKeyFromDifferentSendersIsAllowed() {
        long a = newUser();
        long c = newUser();
        long b = newUser();
        fund(a, "50.00");
        fund(c, "50.00");

        send(a, b, "10.00", "shared-key");
        send(c, b, "10.00", "shared-key");

        assertThat(balanceOf(b)).isEqualByComparingTo("20.00");
    }

    // ---------------------------------------------------------------- concurrency

    @Test
    @DisplayName("Simultaneous retries with one key move money exactly once")
    void concurrentSameKeyMovesMoneyOnce() throws Exception {
        long a = newUser();
        long b = newUser();
        fund(a, "100.00");
        Long toWalletId = walletId(b);
        String key = key();

        List<Callable<TransferResponse>> jobs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            jobs.add(() -> transfers.transfer(a, key, new TransferRequest(toWalletId, money("40.00"))));
        }
        List<TransferResponse> results = runTogether(jobs);

        assertThat(results).extracting(TransferResponse::transactionId).containsOnly(results.get(0).transactionId());
        assertThat(balanceOf(a)).isEqualByComparingTo("60.00");
        assertThat(balanceOf(b)).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("Many simultaneous transfers never lose or create money")
    void concurrentTransfersConserveMoney() throws Exception {
        long a = newUser();
        long b = newUser();
        fund(a, "1000.00");
        Long toWalletId = walletId(b);

        List<Callable<TransferResponse>> jobs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            jobs.add(() -> transfers.transfer(a, key(), new TransferRequest(toWalletId, money("5.00"))));
        }
        runTogether(jobs);

        assertThat(balanceOf(a)).isEqualByComparingTo("960.00");
        assertThat(balanceOf(b)).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("Opposite-direction transfers at the same time do not deadlock")
    void oppositeTransfersDoNotDeadlock() throws Exception {
        long a = newUser();
        long b = newUser();
        fund(a, "500.00");
        fund(b, "500.00");
        Long walletA = walletId(a);
        Long walletB = walletId(b);

        List<Callable<TransferResponse>> jobs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            jobs.add(() -> transfers.transfer(a, key(), new TransferRequest(walletB, money("1.00"))));
            jobs.add(() -> transfers.transfer(b, key(), new TransferRequest(walletA, money("1.00"))));
        }
        runTogether(jobs);

        assertThat(balanceOf(a)).isEqualByComparingTo("500.00");
        assertThat(balanceOf(b)).isEqualByComparingTo("500.00");
    }

    // ---------------------------------------------------------------- invariant

    @Test
    @DisplayName("All wallet balances, funding wallet included, always add up to zero")
    void balancesAlwaysSumToZero() {
        long a = newUser();
        long b = newUser();
        fund(a, "300.00");
        send(a, b, "120.25", key());
        send(b, a, "20.25", key());

        BigDecimal total = wallets.findAll().stream()
                .map(Wallet::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertThat(total).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("A transfer saves one TransferCompleted event with the right payload, not yet published")
    void transferWritesOneOutboxEvent() {
        long a = newUser();
        long b = newUser();
        fund(a, "100.00");

        TransferResponse response = send(a, b, "30.00", key());

        List<OutboxEvent> events = eventsFor(response.transactionId());
        assertThat(events).hasSize(1);
        OutboxEvent event = events.get(0);
        assertThat(event.getEventType()).isEqualTo("TransferCompleted");
        assertThat(event.isPublished()).isFalse();
        String payload = event.getPayload();
        assertThat(((Number) JsonPath.read(payload, "$.transactionId")).longValue())
                .isEqualTo(response.transactionId());
        assertThat(JsonPath.<String>read(payload, "$.transactionType")).isEqualTo("TRANSFER");
        assertThat(((Number) JsonPath.read(payload, "$.fromUserId")).longValue()).isEqualTo(a);
        assertThat(((Number) JsonPath.read(payload, "$.toUserId")).longValue()).isEqualTo(b);
        assertThat(JsonPath.<Number>read(payload, "$.amount").doubleValue()).isEqualTo(30.0);
        assertThat(JsonPath.<String>read(payload, "$.currency")).isEqualTo("INR");
    }

    @Test
    @DisplayName("A top-up event has no sender user, so the funding wallet is not revealed")
    void topUpEventHidesFundingWallet() {
        long user = newUser();

        TransferResponse response = transfers.topUp(user, key(), new TopUpRequest(money("40.00")));

        OutboxEvent event = eventsFor(response.transactionId()).get(0);
        assertThat(JsonPath.<String>read(event.getPayload(), "$.transactionType")).isEqualTo("TOPUP");
        assertThat(JsonPath.<Object>read(event.getPayload(), "$.fromUserId")).isNull();
        assertThat(((Number) JsonPath.read(event.getPayload(), "$.toUserId")).longValue()).isEqualTo(user);
    }

    @Test
    @DisplayName("A failed transfer saves no event")
    void failedTransferWritesNoEvent() {
        long a = newUser();
        long b = newUser();
        fund(a, "10.00");
        long before = outbox.count();

        assertThatThrownBy(() -> send(a, b, "10.01", key())).isInstanceOf(InsufficientFundsException.class);

        assertThat(outbox.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("Repeating a request with the same key does not save a second event")
    void replayWritesNoSecondEvent() {
        long a = newUser();
        long b = newUser();
        fund(a, "100.00");
        String key = key();

        TransferResponse first = send(a, b, "30.00", key);
        send(a, b, "30.00", key);

        assertThat(eventsFor(first.transactionId())).hasSize(1);
    }
}