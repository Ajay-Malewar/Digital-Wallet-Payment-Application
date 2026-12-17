package com.walletplatform.wallet.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

final class AuthenticatedUser {

    private static final Logger log = LoggerFactory.getLogger(AuthenticatedUser.class);

    private AuthenticatedUser() {
    }

    /** Real users have ids of 1 or more. Id 0 is the system funding wallet and is never allowed here. */
    static Long id(Jwt jwt) {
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

    /** Idempotency keys are 1 to 64 characters, so a key plus its prefix always fits the database column. */
    static String idempotencyKey(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header must be 1 to 64 characters");
        }
        return raw;
    }
}