package com.walletplatform.wallet.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.walletplatform.wallet.dto.TopUpRequest;
import com.walletplatform.wallet.dto.TransferResponse;
import com.walletplatform.wallet.service.TransferService;

import jakarta.validation.Valid;

/**
 * DEMO ONLY. Lets any user add money, standing in for a real payment gateway.
 * Disable it outside development with app.topup.enabled=false (environment variable APP_TOPUP_ENABLED=false).
 * When disabled this controller is not created, so the endpoint does not exist.
 */
@RestController
@RequestMapping("/api/v1/wallets/me")
@ConditionalOnProperty(name = "app.topup.enabled", havingValue = "true", matchIfMissing = true)
public class TopUpController {

    private static final Logger log = LoggerFactory.getLogger(TopUpController.class);

    private final TransferService transfers;

    public TopUpController(TransferService transfers) {
        this.transfers = transfers;
    }

    @PostMapping("/topup")
    @ResponseStatus(HttpStatus.CREATED)
    public TransferResponse topUp(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TopUpRequest request) {

        Long userId = AuthenticatedUser.id(jwt);
        String key = AuthenticatedUser.idempotencyKey(idempotencyKey);
        log.debug("POST /api/v1/wallets/me/topup userId={}", userId);
        return transfers.topUp(userId, key, request);
    }
}