package com.walletplatform.wallet.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.walletplatform.wallet.domain.OutboxEvent;
import com.walletplatform.wallet.domain.Transaction;
import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.event.TransferCompletedEvent;
import com.walletplatform.wallet.repo.OutboxEventRepository;

@Service
public class OutboxService {

    public static final String TRANSFER_COMPLETED = "TransferCompleted";

    private final OutboxEventRepository events;
    private final ObjectMapper mapper;
    


    public OutboxService(OutboxEventRepository events, ObjectMapper mapper) {
        this.events = events;
        this.mapper = mapper;
    }

    
    /**
     * Saves the event in the CALLER's database transaction. If the transfer rolls back, so does the event;
     * if it commits, the event is committed with it. MANDATORY makes a call outside a transaction fail loudly.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordTransferCompleted(Transaction txn, Wallet from, Wallet to) {
        TransferCompletedEvent event = new TransferCompletedEvent(
                txn.getId(),
                txn.getType().name(),
                from.isSystemAccount() ? null : from.getUserId(),   // never reveal the funding wallet
                to.getUserId(),
                from.getId(),
                to.getId(),
                txn.getAmount(),
                from.getCurrency(),
                txn.getCreatedAt());
        try {
            String payload = mapper.writeValueAsString(event);
            events.save(new OutboxEvent(String.valueOf(txn.getId()), TRANSFER_COMPLETED, payload));
        } catch (JsonProcessingException e) {
            // Roll the whole transfer back rather than complete it without its event.
            throw new IllegalStateException("Could not serialize event", e);
        }
    }
}