package com.walletplatform.wallet.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.walletplatform.wallet.domain.Wallet;

import jakarta.persistence.LockModeType;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    Optional<Wallet> findByUserId(Long userId);

    /** The system funding wallet. Never hard-code its id; look it up by the flag. */
    Optional<Wallet> findBySystemAccountTrue();

    /**
     * Loads wallets and locks their rows until the surrounding database transaction ends.
     * Other transfers touching the same wallets wait their turn instead of overwriting each other.
     * Always ordered by id, so every transfer locks wallets in the same order. That prevents deadlocks.
     * Must be called inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.id in :ids order by w.id")
    List<Wallet> findAllByIdForUpdate(@Param("ids") Collection<Long> ids);
}