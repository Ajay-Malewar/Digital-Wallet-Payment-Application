package com.walletplatform.user.service;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.walletplatform.user.domain.User;
import com.walletplatform.user.domain.UserRepository;
import com.walletplatform.user.dto.LoginRequest;
import com.walletplatform.user.dto.RegisterRequest;
import com.walletplatform.user.dto.TokenResponse;
import com.walletplatform.user.exception.ConflictException;
import com.walletplatform.user.exception.InvalidCredentialsException;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    public User register(RegisterRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        log.debug("Registration attempt for email={}", maskEmail(email));

        if (users.existsByEmail(email)) {
            log.warn("Registration rejected: email already registered, email={}", maskEmail(email));
            throw new ConflictException("Email is already registered");
        }
        if (users.existsByPhone(req.phone())) {
            log.warn("Registration rejected: phone already registered, email={}", maskEmail(email));
            throw new ConflictException("Phone number is already registered");
        }

        try {
            User user = new User(
                    email,
                    req.phone(),
                    encoder.encode(req.password()),
                    req.fullName().trim());
            User saved = users.save(user);
            log.info("User registered: userId={}", saved.getId());
            return saved;
        } catch (DataIntegrityViolationException e) {
           
            log.warn("Registration conflict caught by database constraint, email={}", maskEmail(email));
            throw new ConflictException("Email or phone is already registered");
        }
    }

    public TokenResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        log.debug("Login attempt for email={}", maskEmail(email));

        User user = users.findByEmail(email).orElseThrow(() -> {
            log.warn("Login failed: unknown email={}", maskEmail(email));
            return new InvalidCredentialsException("Invalid email or password");
        });

        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            log.warn("Login failed: wrong password, userId={}", user.getId());
            throw new InvalidCredentialsException("Invalid email or password");
        }

        log.info("Login successful: userId={}", user.getId());
        return new TokenResponse(jwt.issue(user), "Bearer", jwt.ttlSeconds());
    }

    
    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}