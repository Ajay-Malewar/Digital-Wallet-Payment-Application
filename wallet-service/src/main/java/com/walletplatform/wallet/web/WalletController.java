package com.walletplatform.wallet.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.walletplatform.wallet.dto.WalletResponse;
import com.walletplatform.wallet.service.WalletService;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {

    private static final Logger log = LoggerFactory.getLogger(WalletController.class);

    private final WalletService wallets;

    public WalletController(WalletService wallets) {
        this.wallets = wallets;
    }

    @GetMapping("/me")
    public WalletResponse me(@AuthenticationPrincipal Jwt jwt) {
        Long userId = userIdFrom(jwt);
        log.debug("GET /api/v1/wallets/me userId={}", userId);
        return WalletResponse.from(wallets.getOrCreate(userId));
    }

    /** Real users have ids of 1 or more. Id 0 is the system funding wallet and must never be reachable here. */
    private static Long userIdFrom(Jwt jwt) {
        try {
            long id = Long.parseLong(jwt.getSubject());
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // falls through to the rejection below
        }
        log.warn("Rejected token with invalid subject");
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid token subject");
    }
}