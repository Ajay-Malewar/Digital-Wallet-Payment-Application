package com.walletplatform.assistant.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.web.client.RestClient;

public class AccountTools {

    private final RestClient wallet;
    private final String token;

    public AccountTools(RestClient wallet, String token) {
        this.wallet = wallet;
        this.token = token;
    }

    @Tool(description = "Get the current user's wallet, including the balance")
    public String getMyWallet() {
        return get("/api/v1/wallets/me");
    }

    @Tool(description = "Get the current user's recent transactions, newest first")
    public String getMyTransactions() {
        return get("/api/v1/transactions?size=5");
    }

    private String get(String path) {
        return wallet.get().uri(path)
                .headers(h -> h.setBearerAuth(token))
                .retrieve().body(String.class);
    }
}