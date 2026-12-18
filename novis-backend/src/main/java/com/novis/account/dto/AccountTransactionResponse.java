package com.novis.account.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One transaction as seen from a customer's account. Same fields as TransactionResponse plus
 * the direction and the other party, so the customer sees who paid them or whom they paid.
 *
 * @param direction             IN (money received) or OUT (money sent)
 * @param counterpartyName      the other person; null for deposits
 * @param counterpartyAccount   the other account number; null for deposits
 * @param source                Transfer, Add Money (Razorpay) or Welcome / opening deposit
 */
public record AccountTransactionResponse(
        Long id,
        String idempotencyKey,
        Long fromAccountId,
        Long toAccountId,
        BigDecimal amount,
        String currency,
        String status,
        String description,
        LocalDateTime createdAt,
        String direction,
        String counterpartyName,
        String counterpartyAccount,
        String source
) {}
