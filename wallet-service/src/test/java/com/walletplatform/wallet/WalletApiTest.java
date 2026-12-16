package com.walletplatform.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.walletplatform.wallet.domain.WalletRepository;

@SpringBootTest(properties = "app.jwt.secret=" + WalletApiTest.SECRET)
@AutoConfigureMockMvc
@Testcontainers
class WalletApiTest {

    static final String SECRET = "test-secret-for-wallet-service-tests-0123456789";
    private static final String OTHER_SECRET = "a-completely-different-secret-key-0123456789";
    private static final AtomicLong USER_IDS = new AtomicLong(1000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    MockMvc mvc;

    @Autowired
    WalletRepository wallets;

    // ---------------------------------------------------------------- helpers

    // All tests share one database, so every test uses its own user id.
    private static long newUserId() {
        return USER_IDS.incrementAndGet();
    }

    /** Signs a token the same way the User Service does. */
    private static String token(String secret, long userId, Instant issuedAt, Instant expiresAt) {
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("wallet-platform")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(String.valueOf(userId))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static String validToken(long userId) {
        Instant now = Instant.now();
        return token(SECRET, userId, now, now.plusSeconds(300));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    // ---------------------------------------------------------------- wallet
    // creation

    @Test
    @DisplayName("First call creates an INR wallet with zero balance")
    void firstCallCreatesWallet() throws Exception {
        long userId = newUserId();

        mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer(validToken(userId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").doesNotExist());

        assertThat(wallets.findByUserId(userId)).isPresent();
    }

    @Test
    @DisplayName("Second call returns the same wallet and creates no duplicate")
    void secondCallReturnsSameWallet() throws Exception {
        long userId = newUserId();
        String auth = bearer(validToken(userId));

        String first = mvc.perform(get("/api/v1/wallets/me").header("Authorization", auth))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(get("/api/v1/wallets/me").header("Authorization", auth))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        Integer firstId = JsonPath.read(first, "$.id");
        Integer secondId = JsonPath.read(second, "$.id");
        assertThat(secondId).isEqualTo(firstId);
        assertThat(wallets.findAll().stream().filter(w -> w.getUserId() == userId).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Different users get different wallets")
    void differentUsersGetDifferentWallets() throws Exception {
        long userA = newUserId();
        long userB = newUserId();

        String a = mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer(validToken(userA))))
                .andExpect(jsonPath("$.userId").value(userA))
                .andReturn().getResponse().getContentAsString();
        String b = mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer(validToken(userB))))
                .andExpect(jsonPath("$.userId").value(userB))
                .andReturn().getResponse().getContentAsString();

        Integer idA = JsonPath.read(a, "$.id");
        Integer idB = JsonPath.read(b, "$.id");
        assertThat(idA).isNotEqualTo(idB);
    }

    @Test
    @DisplayName("Simultaneous first requests for one user create exactly one wallet")
    void concurrentFirstRequestsCreateOneWallet() throws Exception {
        long userId = newUserId();
        String auth = bearer(validToken(userId));
        int threads = 8;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await(); // all threads fire at the same moment
                return mvc.perform(get("/api/v1/wallets/me").header("Authorization", auth))
                        .andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        for (Future<Integer> result : results) {
            assertThat(result.get()).isEqualTo(200);
        }
        pool.shutdown();

        assertThat(wallets.findAll().stream().filter(w -> w.getUserId() == userId).count()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- security

    @Test
    @DisplayName("Request without a token returns 401")
    void noTokenIsRejected() throws Exception {
        mvc.perform(get("/api/v1/wallets/me")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Token signed with a different secret returns 401")
    void tokenWithWrongSecretIsRejected() throws Exception {
        Instant now = Instant.now();
        String forged = token(OTHER_SECRET, newUserId(), now, now.plusSeconds(300));

        mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer(forged)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Expired token returns 401")
    void expiredTokenIsRejected() throws Exception {
        Instant now = Instant.now();
        String expired = token(SECRET, newUserId(), now.minusSeconds(7200), now.minusSeconds(3600));

        mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer(expired)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Token for user id 0 (the funding wallet) is forbidden")
    void fundingWalletIsNotReachableThroughTheApi() throws Exception {
        mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer(validToken(0))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Health endpoint is public")
    void healthIsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}