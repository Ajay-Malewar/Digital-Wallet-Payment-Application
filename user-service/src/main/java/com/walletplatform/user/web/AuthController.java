package com.walletplatform.user.web;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.walletplatform.user.dto.LoginRequest;
import com.walletplatform.user.dto.RegisterRequest;
import com.walletplatform.user.dto.TokenResponse;
import com.walletplatform.user.dto.UserResponse;
import com.walletplatform.user.service.AuthService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService auth;
    
    public AuthController(AuthService auth) {
        this.auth = auth;
    }


    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
         log.debug("POST /api/v1/auth/register");
        return UserResponse.from(auth.register(request));

    }


    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        log.debug("POST /api/v1/auth/login");
        return auth.login(request);
    }



}
