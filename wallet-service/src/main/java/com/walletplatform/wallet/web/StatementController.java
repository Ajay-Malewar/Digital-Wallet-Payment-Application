package com.walletplatform.wallet.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.walletplatform.wallet.dto.StatementPage;
import com.walletplatform.wallet.service.StatementService;

@RestController
@RequestMapping("/api/v1/transactions")
public class StatementController {

    private static final Logger log = LoggerFactory.getLogger(StatementController.class);
    private static final int MAX_SIZE = 100;

    private final StatementService statements;

    public StatementController(StatementService statements) {
        this.statements = statements;
    }

    @GetMapping
    public StatementPage statement(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be 0 or more, and size between 1 and " + MAX_SIZE);
        }
        Long userId = AuthenticatedUser.id(jwt);
        log.debug("GET /api/v1/transactions userId={} page={} size={}", userId, page, size);
        return statements.statement(userId, page, size);
    }
}