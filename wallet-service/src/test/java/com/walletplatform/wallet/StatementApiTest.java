package com.walletplatform.wallet;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "app.jwt.secret=" + TestTokens.SECRET)
@AutoConfigureMockMvc
@Testcontainers
class StatementApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    private static final AtomicLong USER_IDS = new AtomicLong(50000);

    @Autowired
    MockMvc mvc;

    private record Scenario(long a, long b, long walletA, long walletB) {
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions post(String path, long userId, String body) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(path)
                .header("Authorization", "Bearer " + TestTokens.forUser(userId))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions statement(long userId, String query) throws Exception {
        return mvc.perform(get("/api/v1/transactions" + query)
                .header("Authorization", "Bearer " + TestTokens.forUser(userId)));
    }

    private long walletIdOf(long userId) throws Exception {
        String json = mvc.perform(get("/api/v1/wallets/me")
                        .header("Authorization", "Bearer " + TestTokens.forUser(userId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    /** User A tops up 100, then sends 30 and 20 to user B. */
    private Scenario scenario() throws Exception {
        long a = USER_IDS.incrementAndGet();
        long b = USER_IDS.incrementAndGet();
        long walletA = walletIdOf(a);
        long walletB = walletIdOf(b);
        post("/api/v1/wallets/me/topup", a, "{\"amount\":100.00}").andExpect(status().isCreated());
        post("/api/v1/transfers", a, "{\"toWalletId\":" + walletB + ",\"amount\":30.00}").andExpect(status().isCreated());
        post("/api/v1/transfers", a, "{\"toWalletId\":" + walletB + ",\"amount\":20.00}").andExpect(status().isCreated());
        return new Scenario(a, b, walletA, walletB);
    }

    // ---------------------------------------------------------------- content

    @Test
    @DisplayName("The sender's statement lists entries newest first, with running balances")
    void senderStatementIsNewestFirst() throws Exception {
        Scenario s = scenario();

        statement(s.a(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].entryType").value("DEBIT"))
                .andExpect(jsonPath("$.items[0].amount").value(20.0))
                .andExpect(jsonPath("$.items[0].balanceAfter").value(50.0))
                .andExpect(jsonPath("$.items[0].counterpartyWalletId").value(s.walletB()))
                .andExpect(jsonPath("$.items[1].entryType").value("DEBIT"))
                .andExpect(jsonPath("$.items[1].amount").value(30.0))
                .andExpect(jsonPath("$.items[1].balanceAfter").value(70.0))
                .andExpect(jsonPath("$.items[2].entryType").value("CREDIT"))
                .andExpect(jsonPath("$.items[2].transactionType").value("TOPUP"))
                .andExpect(jsonPath("$.items[2].balanceAfter").value(100.0));
    }

    @Test
    @DisplayName("A top-up entry does not reveal the funding wallet")
    void topUpHidesFundingWallet() throws Exception {
        Scenario s = scenario();

        statement(s.a(), "")
                .andExpect(jsonPath("$.items[2].transactionType").value("TOPUP"))
                .andExpect(jsonPath("$.items[2].counterpartyWalletId").isEmpty());
    }

    @Test
    @DisplayName("The receiver sees only their own credits, with the sender as counterparty")
    void receiverSeesOnlyOwnEntries() throws Exception {
        Scenario s = scenario();

        statement(s.b(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[0].entryType").value("CREDIT"))
                .andExpect(jsonPath("$.items[0].balanceAfter").value(50.0))
                .andExpect(jsonPath("$.items[0].counterpartyWalletId").value(s.walletA()))
                .andExpect(jsonPath("$.items[1].balanceAfter").value(30.0));
    }

    @Test
    @DisplayName("A user with no wallet gets an empty page")
    void noWalletGivesEmptyPage() throws Exception {
        long newcomer = USER_IDS.incrementAndGet();

        statement(newcomer, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalItems").value(0));
    }

    // ---------------------------------------------------------------- paging

    @Test
    @DisplayName("Pages split the list and report the totals")
    void paging() throws Exception {
        Scenario s = scenario();

        statement(s.a(), "?page=0&size=2")
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.page").value(0));

        statement(s.a(), "?page=1&size=2")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].transactionType").value("TOPUP"));

        statement(s.a(), "?page=5&size=2")
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    @DisplayName("Invalid paging values return 400")
    void invalidPagingReturns400() throws Exception {
        long user = USER_IDS.incrementAndGet();

        statement(user, "?size=0").andExpect(status().isBadRequest());
        statement(user, "?size=101").andExpect(status().isBadRequest());
        statement(user, "?page=-1").andExpect(status().isBadRequest());
        statement(user, "?page=abc").andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- security

    @Test
    @DisplayName("Without a token the statement returns 401")
    void noTokenReturns401() throws Exception {
        mvc.perform(get("/api/v1/transactions")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A token for the funding wallet (user id 0) is forbidden")
    void fundingTokenIsForbidden() throws Exception {
        statement(0L, "").andExpect(status().isForbidden());
    }
}