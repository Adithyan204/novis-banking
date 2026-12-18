package com.novis.scheduler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.admin.dto.AccountReconciliation;
import com.novis.admin.dto.ReconciliationIssue;
import com.novis.admin.dto.ReconciliationReport;
import com.novis.audit.service.AuditService;
import com.novis.transaction.entity.LedgerEntry;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.LedgerEntryRepository;
import com.novis.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Verifies that the ledger is internally consistent. Three groups of checks:
 *
 * 1. Per account: replay every entry in order; each entry's stored balance_after must equal the
 *    running total, the final balance must match, no balance may go negative, no entry may be <= 0.
 * 2. Per transaction: a COMPLETED transfer has exactly one DEBIT on the sender and one CREDIT on the
 *    recipient for the transaction amount; a COMPLETED deposit has exactly one CREDIT; FLAGGED,
 *    PENDING and FAILED transactions have no ledger entries.
 * 3. Bank-wide: transfers only move money between customers, so the sum of all customer balances
 *    must equal the total of all deposits.
 */
@Service
public class ReconciliationService {
    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final String CRITICAL = "CRITICAL";
    private static final String WARNING = "WARNING";

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ReconciliationService(AccountRepository accountRepository,
                                 TransactionRepository transactionRepository,
                                 LedgerEntryRepository ledgerEntryRepository,
                                 AuditService auditService) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.auditService = auditService;
    }

    @Transactional
    public ReconciliationReport run() {
        List<Account> accounts = accountRepository.findAll(Sort.by("id"));
        List<Transaction> transactions = transactionRepository.findAll(Sort.by("id"));
        List<LedgerEntry> entries = ledgerEntryRepository.findAll(Sort.by("id"));

        List<ReconciliationIssue> issues = new ArrayList<>();

        // Index entries by account and by transaction.
        Map<Long, List<LedgerEntry>> byAccount = new HashMap<>();
        Map<Long, List<LedgerEntry>> byTransaction = new HashMap<>();
        for (LedgerEntry e : entries) {
            byAccount.computeIfAbsent(e.getAccount().getId(), k -> new ArrayList<>()).add(e);
            byTransaction.computeIfAbsent(e.getTransaction().getId(), k -> new ArrayList<>()).add(e);
        }

        // 1. Per-account checks.
        List<AccountReconciliation> accountResults = new ArrayList<>();
        BigDecimal totalCustomerBalances = BigDecimal.ZERO;
        for (Account account : accounts) {
            List<LedgerEntry> list = byAccount.getOrDefault(account.getId(), List.of());
            List<String> accountIssues = new ArrayList<>();
            BigDecimal running = BigDecimal.ZERO;
            BigDecimal recorded = BigDecimal.ZERO;
            boolean wentNegative = false;

            for (LedgerEntry e : list) {
                if (e.getAmount() == null || e.getAmount().signum() <= 0) {
                    accountIssues.add("Entry #" + e.getId() + " has a non-positive amount");
                    continue;
                }
                running = e.getEntryType() == LedgerEntry.EntryType.CREDIT
                        ? running.add(e.getAmount())
                        : running.subtract(e.getAmount());
                if (running.signum() < 0) {
                    wentNegative = true;
                }
                recorded = e.getBalanceAfter();
                if (recorded == null || running.compareTo(recorded) != 0) {
                    accountIssues.add("Entry #" + e.getId() + ": stored balance " + fmt(recorded)
                            + " but the running total is " + fmt(running));
                }
            }
            if (wentNegative) {
                accountIssues.add("Balance went below zero (overdraft) at some point");
            }

            String owner = account.getUser() != null ? account.getUser().getEmail() : null;
            boolean consistent = accountIssues.isEmpty();
            accountResults.add(new AccountReconciliation(account.getId(), account.getAccountNumber(), owner,
                    account.getStatus() != null ? account.getStatus().name() : null, list.size(),
                    running, recorded, consistent, accountIssues));
            for (String detail : accountIssues) {
                issues.add(new ReconciliationIssue(CRITICAL, "Account ledger", "Account " + account.getAccountNumber(), detail));
            }
            totalCustomerBalances = totalCustomerBalances.add(running);
        }

        // 2. Per-transaction checks.
        BigDecimal totalDeposits = BigDecimal.ZERO;
        for (Transaction t : transactions) {
            List<LedgerEntry> list = byTransaction.getOrDefault(t.getId(), List.of());
            String ref = "Transaction #" + t.getId();
            boolean isDeposit = t.getFromAccount() == null;

            if (t.getStatus() != Transaction.TransactionStatus.COMPLETED) {
                if (!list.isEmpty()) {
                    issues.add(new ReconciliationIssue(CRITICAL, "Unposted transaction", ref,
                            t.getStatus() + " transaction has " + list.size() + " ledger entries; it should have none"));
                }
                continue;
            }

            long debits = list.stream().filter(e -> e.getEntryType() == LedgerEntry.EntryType.DEBIT).count();
            long credits = list.stream().filter(e -> e.getEntryType() == LedgerEntry.EntryType.CREDIT).count();

            if (isDeposit) {
                totalDeposits = totalDeposits.add(t.getAmount());
                if (debits != 0 || credits != 1) {
                    issues.add(new ReconciliationIssue(CRITICAL, "Deposit posting", ref,
                            "Deposit should have 1 credit and 0 debits, found " + credits + " credit(s) and " + debits + " debit(s)"));
                }
            } else if (debits != 1 || credits != 1) {
                issues.add(new ReconciliationIssue(CRITICAL, "Double entry", ref,
                        "Transfer should have 1 debit and 1 credit, found " + debits + " debit(s) and " + credits + " credit(s)"));
            }

            for (LedgerEntry e : list) {
                if (e.getAmount() == null || e.getAmount().compareTo(t.getAmount()) != 0) {
                    issues.add(new ReconciliationIssue(CRITICAL, "Amount mismatch", ref,
                            "Ledger entry #" + e.getId() + " is " + fmt(e.getAmount()) + " but the transaction is " + fmt(t.getAmount())));
                }
                Long expectedAccount = e.getEntryType() == LedgerEntry.EntryType.DEBIT
                        ? (t.getFromAccount() != null ? t.getFromAccount().getId() : null)
                        : (t.getToAccount() != null ? t.getToAccount().getId() : null);
                if (!Objects.equals(expectedAccount, e.getAccount().getId())) {
                    issues.add(new ReconciliationIssue(CRITICAL, "Wrong account", ref,
                            "Ledger entry #" + e.getId() + " (" + e.getEntryType() + ") is posted to the wrong account"));
                }
            }
        }

        // 3. Bank-wide: balances must equal the money that came in.
        if (totalCustomerBalances.compareTo(totalDeposits) != 0) {
            issues.add(new ReconciliationIssue(CRITICAL, "Bank-wide total", "All accounts",
                    "Customer balances total " + fmt(totalCustomerBalances) + " but deposits total " + fmt(totalDeposits)
                            + " (difference " + fmt(totalCustomerBalances.subtract(totalDeposits)) + ")"));
        }

        boolean passed = issues.stream().noneMatch(i -> CRITICAL.equals(i.severity()));
        ReconciliationReport report = new ReconciliationReport(LocalDateTime.now(), passed, accounts.size(),
                transactions.size(), entries.size(), totalDeposits, totalCustomerBalances, accountResults, issues);

        log.info("Reconciliation finished: {} accounts, {} transactions, {} entries, {} issue(s), passed={}",
                accounts.size(), transactions.size(), entries.size(), issues.size(), passed);
        auditSummary(report);
        return report;
    }

    /** One audit row per run (not per account), plus one per failing account. */
    private void auditSummary(ReconciliationReport report) {
        try {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("passed", report.passed());
            summary.put("accounts", report.accountsChecked());
            summary.put("transactions", report.transactionsChecked());
            summary.put("issues", report.issues().size());
            summary.put("totalDeposits", report.totalDeposits());
            summary.put("totalCustomerBalances", report.totalCustomerBalances());
            auditService.log(null, report.passed() ? "RECONCILIATION_PASSED" : "RECONCILIATION_FAILED",
                    "Ledger", null, objectMapper.writeValueAsString(summary), null);
            for (AccountReconciliation a : report.accounts()) {
                if (!a.consistent()) {
                    auditService.log(null, "RECONCILIATION_MISMATCH", "Account", a.accountId(),
                            String.join("; ", a.issues()), null);
                }
            }
        } catch (Exception e) {
            log.error("Could not write reconciliation audit entry", e);
        }
    }

    private static String fmt(BigDecimal v) {
        return v == null ? "null" : v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
