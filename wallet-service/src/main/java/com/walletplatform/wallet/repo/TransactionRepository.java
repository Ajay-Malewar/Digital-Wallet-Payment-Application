package com.walletplatform.wallet.domain;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByFromWalletIdAndIdempotencyKey(Long fromWalletId, String idempotencyKey);
}