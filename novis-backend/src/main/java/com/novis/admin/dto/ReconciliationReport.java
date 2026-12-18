package com.novis.admin.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Full reconciliation report.
 *
 * totalDeposits is the money that entered the bank (welcome/opening deposits and Add Money).
 * Transfers only move money between customers, so totalCustomerBalances must equal it.
 */
public record ReconciliationReport(
        LocalDateTime generatedAt,
        boolean passed,
        int accountsChecked,
        int transactionsChecked,
        int ledgerEntriesChecked,
        BigDecimal totalDeposits,
        BigDecimal totalCustomerBalances,
        List<AccountReconciliation> accounts,
        List<ReconciliationIssue> issues
) {}
