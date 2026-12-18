package com.novis.admin.dto;

/** A problem found by reconciliation. severity: CRITICAL (money is wrong) or WARNING. */
public record ReconciliationIssue(
        String severity,
        String check,
        String reference,
        String detail
) {}
