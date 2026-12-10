package com.novis.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/** Request/response records for the "Add money" (Razorpay test mode) API. */
public final class PaymentDtos {
    private PaymentDtos() {}

    public record PaymentConfigResponse(boolean enabled, String keyId, BigDecimal inrPerUsd,
                                        BigDecimal minAmountInr, BigDecimal maxAmountInr) {}

    public record CreateOrderRequest(@NotNull Long accountId, @NotNull @Positive BigDecimal amountInr) {}

    public record CreateOrderResponse(String orderId, String keyId, long amountMinor, String currency,
                                      BigDecimal creditAmount, String creditCurrency,
                                      String customerName, String customerEmail) {}

    public record VerifyPaymentRequest(@NotBlank String orderId, @NotBlank String paymentId,
                                       @NotBlank String signature) {}

    public record PaymentResultResponse(String orderId, String status, BigDecimal creditAmount,
                                        String creditCurrency, Long transactionId) {}
}
