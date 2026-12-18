package com.novis.admin.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Response types for the admin "All Transactions" monitor. */
public final class AdminTransactionDtos {
    private AdminTransactionDtos() {}

    /** One side of a transaction. Null on the sender side for deposits. */
    public record Party(Long accountId, String accountNumber, String name, String email) {}

    public record TransactionRow(
            Long id,
            String type,          // TRANSFER or DEPOSIT
            String source,        // Transfer / Add Money (Razorpay) / Welcome or opening deposit
            String status,
            BigDecimal amount,
            String currency,
            String description,
            Party from,
            Party to,
            String initiatedBy,
            String ipAddress,
            LocalDateTime createdAt,
            LocalDateTime completedAt,
            List<String> fraudRules
    ) {}

    public record PageResult<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}

    public record Summary(
            long totalTransactions,
            long completed,
            long flagged,
            long failed,
            long pending,
            BigDecimal completedTransferVolume,
            BigDecimal completedDepositVolume,
            long transfersLast24h,
            BigDecimal transferVolumeLast24h
    ) {}
}
