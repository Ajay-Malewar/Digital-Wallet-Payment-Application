package com.walletplatform.wallet.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.domain.WalletRepository;

@Service
public class WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletService.class);

    private final WalletRepository wallets;

    public WalletService(WalletRepository wallets) {
        this.wallets = wallets;
    }

    /**
     * Returns the user's wallet, creating it on first use.
     *
     * Deliberately NOT @Transactional. If two requests race, the unique key on
     * user_id rejects the second insert. PostgreSQL marks a transaction as failed
     * after any error, so a follow-up read inside the same transaction would also
     * fail. Without @Transactional, each repository call runs in its own short
     * transaction, and the read after the failed insert works normally.
     */
    public Wallet getOrCreate(Long userId) {
        return wallets.findByUserId(userId)
                .orElseGet(() -> createWallet(userId));
    }

    private Wallet createWallet(Long userId) {
        try {
            Wallet created = wallets.saveAndFlush(new Wallet(userId));
            log.info("Wallet created: walletId={}, userId={}", created.getId(), userId);
            return created;
        } catch (DataIntegrityViolationException race) {
            // Another request created this user's wallet a moment ago. Use that one.
            log.debug("Wallet already created by a concurrent request: userId={}", userId);
            return wallets.findByUserId(userId).orElseThrow(() -> race);
        }
    }
}