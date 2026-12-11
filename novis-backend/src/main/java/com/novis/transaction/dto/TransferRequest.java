package com.novis.transaction.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Transfer request. The recipient is identified by toAccountNumber (the 10-digit number users
 * share); toAccountId is still accepted for API clients that use the internal id.
 */
public record TransferRequest(
        @NotNull(message = "Choose the account to send from") Long fromAccountId,
        Long toAccountId,
        String toAccountNumber,
        @NotNull(message = "Enter an amount") @DecimalMin(value = "0.01", message = "Amount must be at least 0.01") BigDecimal amount,
        @NotBlank(message = "Currency is required") String currency,
        String description
) {
    @AssertTrue(message = "Enter the recipient's account number")
    public boolean isRecipientProvided() {
        return toAccountId != null || (toAccountNumber != null && !toAccountNumber.isBlank());
    }
}
