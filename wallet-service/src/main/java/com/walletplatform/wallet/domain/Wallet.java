package com.walletplatform.wallet.domain;

import java.math.BigDecimal;
import java.time.Instant;

import com.walletplatform.wallet.exception.InsufficientFundsException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "wallets")
public class Wallet {

    private static final String ACTIVE = "ACTIVE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(nullable = false)
    private String currency = "INR";

    @Column(nullable = false)
    private BigDecimal balance = BigDecimal.ZERO;

    @Column(nullable = false)
    private String status = ACTIVE;

    @Column(name = "system_account", nullable = false)
    private boolean systemAccount;

    @Version
    private Long version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected Wallet() {
    }

    public Wallet(Long userId) {
        this.userId = userId;
    }

    public void credit(BigDecimal amount) {
        requireValidAmount(amount);
        requireActive();
        this.balance = this.balance.add(amount);
    }

    public void debit(BigDecimal amount) {
        requireValidAmount(amount);
        requireActive();
        // The funding wallet is the only one allowed to go below zero.
        if (!systemAccount && this.balance.compareTo(amount) < 0) {
            throw new InsufficientFundsException();
        }
        this.balance = this.balance.subtract(amount);
    }

    public void freeze() {
        this.status = "FROZEN";
    }

    public boolean isActive() {
        return ACTIVE.equals(status);
    }

    private static void requireValidAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }
        if (amount.scale() > 2) {
            throw new IllegalArgumentException("Amount cannot have more than 2 decimal places");
        }
    }

    private void requireActive() {
        if (!isActive()) {
            throw new IllegalStateException("Wallet is not active");
        }
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public String getStatus() {
        return status;
    }

    public boolean isSystemAccount() {
        return systemAccount;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}