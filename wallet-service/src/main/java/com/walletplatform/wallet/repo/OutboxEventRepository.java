package com.walletplatform.wallet.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import com.walletplatform.wallet.domain.OutboxEvent;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {
}