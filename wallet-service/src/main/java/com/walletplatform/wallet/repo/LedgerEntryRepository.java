package com.walletplatform.wallet.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.walletplatform.wallet.domain.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    List<LedgerEntry> findByTransactionId(Long transactionId);
        Page<LedgerEntry> findByWalletId(Long walletId, Pageable pageable);
}