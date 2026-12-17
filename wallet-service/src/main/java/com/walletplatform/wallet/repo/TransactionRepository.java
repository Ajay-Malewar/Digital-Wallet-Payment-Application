package com.walletplatform.wallet.repo;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.walletplatform.wallet.domain.Transaction;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByFromWalletIdAndIdempotencyKey(Long fromWalletId, String idempotencyKey);
}