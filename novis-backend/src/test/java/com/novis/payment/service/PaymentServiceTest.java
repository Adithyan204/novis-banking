package com.novis.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.audit.service.AuditService;
import com.novis.auth.entity.User;
import com.novis.auth.repository.UserRepository;
import com.novis.common.exception.PaymentException;
import com.novis.payment.dto.PaymentDtos.PaymentResultResponse;
import com.novis.payment.dto.PaymentDtos.VerifyPaymentRequest;
import com.novis.payment.entity.PaymentOrder;
import com.novis.payment.repository.PaymentOrderRepository;
import com.novis.transaction.service.DepositService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentServiceTest {

    @Mock private PaymentOrderRepository paymentOrderRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private UserRepository userRepository;
    @Mock private DepositService depositService;
    @Mock private RazorpayGateway gateway;
    @Mock private AuditService auditService;

    private PaymentService paymentService;
    private User user;
    private PaymentOrder order;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        paymentService = new PaymentService(paymentOrderRepository, accountRepository, userRepository,
                depositService, gateway, auditService, new ObjectMapper());

        user = User.builder().id(1L).email("a@test.com").build();
        Account account = Account.builder().user(user).accountNumber("1234567890").build();
        order = new PaymentOrder();
        order.setUser(user);
        order.setAccount(account);
        order.setProviderOrderId("order_123");
        order.setAmountMinor(83500L);
        order.setChargeCurrency("INR");
        order.setCreditAmount(new BigDecimal("10.00"));
        order.setCreditCurrency("USD");
    }

    @Test
    void hmacMatchesKnownVector() {
        assertEquals("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8",
                RazorpayGateway.hmacSha256Hex("The quick brown fox jumps over the lazy dog", "key"));
    }

    @Test
    void verify_rejectsBadSignature() {
        when(gateway.isValidPaymentSignature(any(), any(), any())).thenReturn(false);
        assertThrows(PaymentException.class, () -> paymentService.verify(1L,
                new VerifyPaymentRequest("order_123", "pay_1", "bad"), null));
        verifyNoInteractions(depositService);
    }

    @Test
    void verify_creditsOnce() {
        when(gateway.isValidPaymentSignature("order_123", "pay_1", "sig")).thenReturn(true);
        when(paymentOrderRepository.findByProviderOrderIdForUpdate("order_123")).thenReturn(Optional.of(order));
        when(depositService.postDeposit(any(), any(), any(), anyString(), anyString())).thenReturn(Optional.empty());

        PaymentResultResponse first = paymentService.verify(1L, new VerifyPaymentRequest("order_123", "pay_1", "sig"), null);
        PaymentResultResponse second = paymentService.verify(1L, new VerifyPaymentRequest("order_123", "pay_1", "sig"), null);

        assertEquals("PAID", first.status());
        assertEquals("PAID", second.status());
        verify(depositService, times(1)).postDeposit(eq(user), any(), eq(new BigDecimal("10.00")),
                eq("razorpay-order_123"), anyString());
    }

    @Test
    void verify_rejectsOtherUsersOrder() {
        when(gateway.isValidPaymentSignature(any(), any(), any())).thenReturn(true);
        when(paymentOrderRepository.findByProviderOrderIdForUpdate("order_123")).thenReturn(Optional.of(order));
        assertThrows(PaymentException.class, () -> paymentService.verify(2L,
                new VerifyPaymentRequest("order_123", "pay_1", "sig"), null));
        verifyNoInteractions(depositService);
    }
}
