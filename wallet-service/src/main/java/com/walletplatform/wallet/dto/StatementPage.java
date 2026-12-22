package com.walletplatform.wallet.dto;

import java.util.List;

public record StatementPage(
        List<StatementEntry> items,
        int page,
        int size,
        long totalItems,
        int totalPages) {
}