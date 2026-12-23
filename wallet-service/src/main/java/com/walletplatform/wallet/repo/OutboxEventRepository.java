package com.walletplatform.wallet.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import com.walletplatform.wallet.domain.OutboxEvent;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

        /** Locks the oldest unsent events. Rows locked by another relay are skipped. Call inside a transaction. */
    @Query(value = "select * from outbox_events where published = false order by id limit :limit for update skip locked",
            nativeQuery = true)
    List<OutboxEvent> lockNextBatch(@Param("limit") int limit);
}