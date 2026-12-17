package com.walletplatform.wallet.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.walletplatform.wallet.domain.LedgerEntry;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    List<LedgerEntry> findByTransactionId(Long transactionId);
}