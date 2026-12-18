package com.novis.admin.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Reconciliation result for one account.
 *
 * @param ledgerBalance   balance recomputed from every ledger entry (credits minus debits)
 * @param recordedBalance running balance stored on the account's latest ledger entry
 */
public record AccountReconciliation(
        Long accountId,
        String accountNumber,
        String ownerEmail,
        String status,
        int entryCount,
        BigDecimal ledgerBalance,
        BigDecimal recordedBalance,
        boolean consistent,
        List<String> issues
) {}
