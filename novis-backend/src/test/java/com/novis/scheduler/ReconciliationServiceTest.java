package com.novis.scheduler;

import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.admin.dto.ReconciliationReport;
import com.novis.audit.service.AuditService;
import com.novis.auth.entity.User;
import com.novis.transaction.entity.LedgerEntry;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.LedgerEntryRepository;
import com.novis.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class ReconciliationServiceTest {

    @Mock private AccountRepository accountRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private LedgerEntryRepository ledgerEntryRepository;
    @Mock private AuditService auditService;

    private ReconciliationService service;
    private Account alice;
    private Account bob;
    private final List<Transaction> transactions = new ArrayList<>();
    private final List<LedgerEntry> entries = new ArrayList<>();
    private long nextEntryId = 1;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new ReconciliationService(accountRepository, transactionRepository, ledgerEntryRepository, auditService);

        alice = Account.builder().id(1L).accountNumber("1111111111")
                .user(User.builder().id(1L).email("alice@test.com").build()).build();
        bob = Account.builder().id(2L).accountNumber("2222222222")
                .user(User.builder().id(2L).email("bob@test.com").build()).build();

        when(accountRepository.findAll(any(Sort.class))).thenReturn(List.of(alice, bob));
        when(transactionRepository.findAll(any(Sort.class))).thenReturn(transactions);
        when(ledgerEntryRepository.findAll(any(Sort.class))).thenReturn(entries);

        // A healthy ledger: Alice and Bob each deposit 1000, then Alice sends Bob 200.
        Transaction depA = tx(1L, null, alice, "1000", Transaction.TransactionStatus.COMPLETED);
        entry(depA, alice, LedgerEntry.EntryType.CREDIT, "1000", "1000");
        Transaction depB = tx(2L, null, bob, "1000", Transaction.TransactionStatus.COMPLETED);
        entry(depB, bob, LedgerEntry.EntryType.CREDIT, "1000", "1000");
        Transaction transfer = tx(3L, alice, bob, "200", Transaction.TransactionStatus.COMPLETED);
        entry(transfer, alice, LedgerEntry.EntryType.DEBIT, "200", "800");
        entry(transfer, bob, LedgerEntry.EntryType.CREDIT, "200", "1200");
    }

    @Test
    void cleanLedgerPasses() {
        ReconciliationReport report = service.run();
        assertTrue(report.passed(), () -> "unexpected issues: " + report.issues());
        assertEquals(0, new BigDecimal("2000").compareTo(report.totalDeposits()));
        assertEquals(0, new BigDecimal("2000").compareTo(report.totalCustomerBalances()));
        assertTrue(report.accounts().stream().allMatch(a -> a.consistent()));
    }

    @Test
    void tamperedRunningBalanceIsCaught() {
        entries.set(2, LedgerEntry.builder().id(entries.get(2).getId()).transaction(entries.get(2).getTransaction())
                .account(alice).entryType(LedgerEntry.EntryType.DEBIT).amount(new BigDecimal("200"))
                .balanceAfter(new BigDecimal("900")).build());
        ReconciliationReport report = service.run();
        assertFalse(report.passed());
        assertFalse(report.accounts().get(0).consistent());
    }

    @Test
    void doublePostedTransferIsCaught() {
        Transaction transfer = transactions.get(2);
        entry(transfer, alice, LedgerEntry.EntryType.DEBIT, "200", "600");
        entry(transfer, bob, LedgerEntry.EntryType.CREDIT, "200", "1400");
        ReconciliationReport report = service.run();
        assertFalse(report.passed());
        assertTrue(report.issues().stream().anyMatch(i -> i.check().equals("Double entry")));
    }

    @Test
    void overdraftIsCaught() {
        Transaction big = tx(4L, alice, bob, "5000", Transaction.TransactionStatus.COMPLETED);
        entry(big, alice, LedgerEntry.EntryType.DEBIT, "5000", "-4200");
        entry(big, bob, LedgerEntry.EntryType.CREDIT, "5000", "6200");
        ReconciliationReport report = service.run();
        assertFalse(report.passed());
        assertTrue(report.accounts().get(0).issues().stream().anyMatch(s -> s.contains("below zero")));
    }

    @Test
    void flaggedTransactionWithLedgerEntriesIsCaught() {
        Transaction held = tx(4L, alice, bob, "50", Transaction.TransactionStatus.FLAGGED);
        entry(held, alice, LedgerEntry.EntryType.DEBIT, "50", "750");
        entry(held, bob, LedgerEntry.EntryType.CREDIT, "50", "1250");
        ReconciliationReport report = service.run();
        assertFalse(report.passed());
        assertTrue(report.issues().stream().anyMatch(i -> i.check().equals("Unposted transaction")));
    }

    private Transaction tx(Long id, Account from, Account to, String amount, Transaction.TransactionStatus status) {
        Transaction t = Transaction.builder().id(id).fromAccount(from).toAccount(to)
                .amount(new BigDecimal(amount)).currency("USD").status(status).build();
        transactions.add(t);
        return t;
    }

    private void entry(Transaction t, Account account, LedgerEntry.EntryType type, String amount, String balanceAfter) {
        entries.add(LedgerEntry.builder().id(nextEntryId++).transaction(t).account(account).entryType(type)
                .amount(new BigDecimal(amount)).balanceAfter(new BigDecimal(balanceAfter)).build());
    }
}
