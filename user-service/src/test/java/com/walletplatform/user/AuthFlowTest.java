package com.walletplatform.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.jayway.jsonpath.JsonPath;
import com.walletplatform.user.domain.User;
import com.walletplatform.user.domain.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthFlowTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    private static final String PASSWORD = "Str0ngPass!";
    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    // ---------------------------------------------------------------- helpers

    // All tests share one database, so every test uses its own email and phone.
    private static String uniqueEmail() {
        return "user" + COUNTER.incrementAndGet() + "@example.com";
    }

    private static String uniquePhone() {
        return "+9198" + String.format("%08d", COUNTER.incrementAndGet());
    }

    private static String registerBody(String email, String phone, String password) {
        return """
                {"email":"%s","phone":"%s","password":"%s","fullName":"Test User"}
                """.formatted(email, phone, password);
    }

    private static String loginBody(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private org.springframework.test.web.servlet.ResultActions register(String email, String phone) throws Exception {
        return mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerBody(email, phone, PASSWORD)));
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(email, password)));
    }

    /** Registers a new user, logs in, and returns the access token. */
    private String registerAndLogin(String email) throws Exception {
        register(email, uniquePhone()).andExpect(status().isCreated());
        String json = login(email, PASSWORD)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.accessToken");
    }

    // ---------------------------------------------------------------- registration

    @Test
    @DisplayName("Register returns 201 with the user and without any password field")
    void registerReturnsUserWithoutPassword() throws Exception {
        String email = uniqueEmail();

        register(email, uniquePhone())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.kycStatus").value("PENDING"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    @DisplayName("Email is stored in lowercase")
    void emailIsLowercased() throws Exception {
        String email = uniqueEmail();

        register(email.toUpperCase(), uniquePhone())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    @DisplayName("Password is stored as a BCrypt hash, never in plain text")
    void passwordIsStoredHashed() throws Exception {
        String email = uniqueEmail();
        register(email, uniquePhone()).andExpect(status().isCreated());

        User saved = users.findByEmail(email).orElseThrow();

        assertThat(saved.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(saved.getPasswordHash()).startsWith("$2");
        assertThat(saved.getPasswordHash()).hasSize(60);
        assertThat(saved.getKycStatus()).isEqualTo("PENDING");
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Registering the same email twice returns 409")
    void duplicateEmailIsRejected() throws Exception {
        String email = uniqueEmail();
        register(email, uniquePhone()).andExpect(status().isCreated());

        register(email, uniquePhone())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("Registering the same phone twice returns 409")
    void duplicatePhoneIsRejected() throws Exception {
        String phone = uniquePhone();
        register(uniqueEmail(), phone).andExpect(status().isCreated());

        register(uniqueEmail(), phone).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Invalid input returns 400 with a message for each bad field")
    void invalidInputReturnsFieldErrors() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerBody("not-an-email", "12", "short")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.phone").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    // ---------------------------------------------------------------- login

    @Test
    @DisplayName("Login returns a Bearer token with three JWT parts")
    void loginReturnsToken() throws Exception {
        String email = uniqueEmail();
        register(email, uniquePhone()).andExpect(status().isCreated());

        String json = login(email, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn().getResponse().getContentAsString();

        String token = JsonPath.read(json, "$.accessToken");
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    @DisplayName("Login works when the email is typed in a different case")
    void loginIsCaseInsensitiveForEmail() throws Exception {
        String email = uniqueEmail();
        register(email, uniquePhone()).andExpect(status().isCreated());

        login(email.toUpperCase(), PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Wrong password and unknown email give the same 401 response")
    void badCredentialsGiveIdenticalResponses() throws Exception {
        String email = uniqueEmail();
        register(email, uniquePhone()).andExpect(status().isCreated());

        String wrongPassword = login(email, "WrongPassword1!")
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = login("nobody@example.com", PASSWORD)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        String detail1 = JsonPath.read(wrongPassword, "$.detail");
        String detail2 = JsonPath.read(unknownEmail, "$.detail");
        assertThat(detail1).isEqualTo(detail2); // attackers cannot tell which emails exist
    }

    // ---------------------------------------------------------------- protected
    // endpoint

    @Test
    @DisplayName("GET /users/me with a valid token returns the caller's own profile")
    void meReturnsOwnProfile() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    @DisplayName("GET /users/me without a token returns 401")
    void meWithoutTokenIsRejected() throws Exception {
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /users/me with a tampered token returns 401")
    void meWithTamperedTokenIsRejected() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        // change one character inside the signature part
        int i = token.length() - 10;
        char swapped = token.charAt(i) == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, i) + swapped + token.substring(i + 1);

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }
}