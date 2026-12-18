package com.novis.admin.service;

import com.novis.account.entity.Account;
import com.novis.admin.dto.AdminTransactionDtos.PageResult;
import com.novis.admin.dto.AdminTransactionDtos.Summary;
import com.novis.admin.dto.AdminTransactionDtos.TransactionRow;
import com.novis.auth.entity.User;
import com.novis.common.exception.BadRequestException;
import com.novis.fraud.entity.FraudFlag;
import com.novis.fraud.repository.FraudFlagRepository;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

class AdminTransactionServiceTest {

    @Mock private TransactionRepository transactionRepository;
    @Mock private FraudFlagRepository fraudFlagRepository;
    private AdminTransactionService service;

    private Account alice;
    private Account bob;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new AdminTransactionService(transactionRepository, fraudFlagRepository);
        alice = Account.builder().id(1L).accountNumber("1111111111")
                .user(User.builder().id(1L).email("alice@test.com").fullName("Alice").build()).build();
        bob = Account.builder().id(2L).accountNumber("2222222222")
                .user(User.builder().id(2L).email("bob@test.com").fullName("Bob").build()).build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void search_mapsSenderRecipientSourceAndFraudRules() {
        Transaction transfer = Transaction.builder().id(10L).fromAccount(alice).toAccount(bob)
                .amount(new BigDecimal("50.00")).currency("USD").idempotencyKey("abc")
                .status(Transaction.TransactionStatus.FLAGGED).build();
        Transaction topUp = Transaction.builder().id(11L).fromAccount(null).toAccount(alice)
                .amount(new BigDecimal("11.97")).currency("USD").idempotencyKey("razorpay-order_1")
                .status(Transaction.TransactionStatus.COMPLETED).build();
        when(transactionRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(transfer, topUp), PageRequest.of(0, 25), 2));
        FraudFlag flag = org.mockito.Mockito.mock(FraudFlag.class);
        when(flag.getTransaction()).thenReturn(transfer);
        when(flag.getRuleTriggered()).thenReturn("NEW_BENEFICIARY");
        when(fraudFlagRepository.findByTransactionIdIn(anyCollection())).thenReturn(List.of(flag));

        PageResult<TransactionRow> page = service.search(null, "all", null, null, null, null, 0, 25);

        assertEquals(2, page.totalElements());
        TransactionRow t = page.content().get(0);
        assertEquals("TRANSFER", t.type());
        assertEquals("alice@test.com", t.from().email());
        assertEquals("Bob", t.to().name());
        assertEquals(List.of("NEW_BENEFICIARY"), t.fraudRules());

        TransactionRow d = page.content().get(1);
        assertEquals("DEPOSIT", d.type());
        assertNull(d.from());
        assertEquals("Add Money (Razorpay)", d.source());
    }

    @Test
    void search_rejectsUnknownStatus() {
        assertThrows(BadRequestException.class, () -> service.search(null, "BOGUS", null, null, null, null, 0, 25));
    }

    @Test
    void summary_countsByStatus() {
        when(transactionRepository.countByStatus()).thenReturn(List.of(
                new Object[]{Transaction.TransactionStatus.COMPLETED, 5L},
                new Object[]{Transaction.TransactionStatus.FLAGGED, 2L}));
        when(transactionRepository.sumTransferAmount(any())).thenReturn(new BigDecimal("1000"));
        when(transactionRepository.sumDepositAmount(any())).thenReturn(new BigDecimal("3000"));
        when(transactionRepository.countTransfersSince(any(), any())).thenReturn(1L);
        when(transactionRepository.sumTransfersSince(any(), any())).thenReturn(new BigDecimal("50"));

        Summary s = service.summary();
        assertEquals(7, s.totalTransactions());
        assertEquals(5, s.completed());
        assertEquals(2, s.flagged());
        assertEquals(0, s.failed());
        assertEquals(0, new BigDecimal("3000").compareTo(s.completedDepositVolume()));
    }
}
