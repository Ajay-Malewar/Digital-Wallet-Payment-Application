package com.walletplatform.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Pattern(regexp = "^\\+?[0-9]{10,15}$",
                message = "must be 10-15 digits, optional leading +") String phone,
        @NotBlank @Size(min = 8, max = 72,
                message = "must be 8-72 characters") String password,
        @NotBlank @Size(max = 150) String fullName) {
}