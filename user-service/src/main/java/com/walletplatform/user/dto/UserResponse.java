package com.walletplatform.user.dto;

import com.walletplatform.user.domain.User;

public record UserResponse(
        Long id,
        String email,
        String phone,
        String fullName,
        String kycStatus) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getPhone(),
                user.getFullName(),
                user.getKycStatus());
    }
}