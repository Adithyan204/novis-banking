package com.novis.payment.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.audit.service.AuditService;
import com.novis.auth.entity.User;
import com.novis.auth.repository.UserRepository;
import com.novis.common.exception.KycNotVerifiedException;
import com.novis.common.exception.PaymentException;
import com.novis.common.exception.ResourceNotFoundException;
import com.novis.payment.dto.PaymentDtos.CreateOrderRequest;
import com.novis.payment.dto.PaymentDtos.CreateOrderResponse;
import com.novis.payment.dto.PaymentDtos.PaymentConfigResponse;
import com.novis.payment.dto.PaymentDtos.PaymentResultResponse;
import com.novis.payment.dto.PaymentDtos.VerifyPaymentRequest;
import com.novis.payment.entity.PaymentOrder;
import com.novis.payment.repository.PaymentOrderRepository;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.service.DepositService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * "Add money" through Razorpay (test mode).
 *
 * Flow: createOrder -> user pays in Razorpay Checkout -> verify (browser callback) and/or
 * webhook -> one ledger deposit per order. The rupee amount charged is converted into the
 * account's currency at a fixed demo rate, matching the transfer page.
 */
@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final String CHARGE_CURRENCY = "INR";

    private final PaymentOrderRepository paymentOrderRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final DepositService depositService;
    private final RazorpayGateway gateway;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Value("${novis.payments.inr-per-usd:83.5}")
    private BigDecimal inrPerUsd = new BigDecimal("83.5");
    @Value("${novis.payments.min-amount-inr:10}")
    private BigDecimal minAmountInr = new BigDecimal("10");
    @Value("${novis.payments.max-amount-inr:100000}")
    private BigDecimal maxAmountInr = new BigDecimal("100000");

    public PaymentService(PaymentOrderRepository paymentOrderRepository,
                          AccountRepository accountRepository,
                          UserRepository userRepository,
                          DepositService depositService,
                          RazorpayGateway gateway,
                          AuditService auditService,
                          ObjectMapper objectMapper) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.depositService = depositService;
        this.gateway = gateway;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    public PaymentConfigResponse config() {
        boolean enabled = gateway.isEnabled();
        return new PaymentConfigResponse(enabled, enabled ? gateway.getKeyId() : null,
                inrPerUsd, minAmountInr, maxAmountInr);
    }

    @Transactional
    public CreateOrderResponse createOrder(Long userId, CreateOrderRequest req, HttpServletRequest httpReq) {
        if (!gateway.isEnabled()) {
            throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "Add money is not configured on this server");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (user.getKycStatus() != User.KycStatus.VERIFIED) {
            throw new KycNotVerifiedException("Complete KYC verification before adding money");
        }

        BigDecimal amountInr = req.amountInr().setScale(2, RoundingMode.HALF_UP);
        if (amountInr.compareTo(minAmountInr) < 0 || amountInr.compareTo(maxAmountInr) > 0) {
            throw new PaymentException(HttpStatus.BAD_REQUEST,
                    "Amount must be between ₹" + minAmountInr.toPlainString() + " and ₹" + maxAmountInr.toPlainString());
        }

        Account account = accountRepository.findById(req.accountId())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        if (!account.getUser().getId().equals(userId)) {
            throw new PaymentException(HttpStatus.FORBIDDEN, "You can only add money to your own account");
        }
        if (account.getStatus() != Account.AccountStatus.ACTIVE) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "This account is not active");
        }

        BigDecimal creditAmount = toAccountCurrency(amountInr, account.getCurrency());
        long amountMinor = amountInr.movePointRight(2).longValueExact();
        String receipt = "novis-" + account.getId() + "-" + System.currentTimeMillis();

        String orderId = gateway.createOrder(amountMinor, CHARGE_CURRENCY, receipt,
                Map.of("accountNumber", account.getAccountNumber(), "userId", String.valueOf(userId)));

        PaymentOrder order = new PaymentOrder();
        order.setUser(user);
        order.setAccount(account);
        order.setProviderOrderId(orderId);
        order.setAmountMinor(amountMinor);
        order.setChargeCurrency(CHARGE_CURRENCY);
        order.setCreditAmount(creditAmount);
        order.setCreditCurrency(account.getCurrency());
        order = paymentOrderRepository.save(order);

        auditService.log(userId, "ADD_MONEY_INITIATED", "PaymentOrder", order.getId(),
                "₹" + amountInr.toPlainString() + " via Razorpay order " + orderId, httpReq);

        return new CreateOrderResponse(orderId, gateway.getKeyId(), amountMinor, CHARGE_CURRENCY,
                creditAmount, account.getCurrency(), user.getFullName(), user.getEmail());
    }

    /** Called by the browser after Checkout succeeds. The signature proves the payment is genuine. */
    @Transactional
    public PaymentResultResponse verify(Long userId, VerifyPaymentRequest req, HttpServletRequest httpReq) {
        if (!gateway.isValidPaymentSignature(req.orderId(), req.paymentId(), req.signature())) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Payment verification failed");
        }
        PaymentOrder order = paymentOrderRepository.findByProviderOrderIdForUpdate(req.orderId())
                .orElseThrow(() -> new ResourceNotFoundException("Payment order not found"));
        if (!order.getUser().getId().equals(userId)) {
            throw new PaymentException(HttpStatus.FORBIDDEN, "This payment belongs to another user");
        }
        return credit(order, req.paymentId(), httpReq);
    }

    /** Razorpay webhook: backup path that credits the order even if the browser closed early. */
    @Transactional
    public void handleWebhook(String rawBody, String signature) {
        if (!gateway.isValidWebhookSignature(rawBody, signature)) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Invalid webhook signature");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception e) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Invalid webhook body");
        }
        String event = root.path("event").asText();
        if (!"payment.captured".equals(event) && !"order.paid".equals(event)) {
            return; // other events are acknowledged and ignored
        }
        JsonNode payment = root.path("payload").path("payment").path("entity");
        String orderId = payment.path("order_id").asText(null);
        String paymentId = payment.path("id").asText(null);
        if (orderId == null) {
            return;
        }
        Optional<PaymentOrder> order = paymentOrderRepository.findByProviderOrderIdForUpdate(orderId);
        if (order.isEmpty()) {
            log.warn("Webhook for unknown Razorpay order {}", orderId);
            return;
        }
        credit(order.get(), paymentId, null);
    }

    private PaymentResultResponse credit(PaymentOrder order, String paymentId, HttpServletRequest httpReq) {
        if (order.getStatus() != PaymentOrder.Status.PAID) {
            Optional<Transaction> tx = depositService.postDeposit(order.getUser(), order.getAccount(),
                    order.getCreditAmount(), "razorpay-" + order.getProviderOrderId(),
                    "Added money via Razorpay (test mode)");
            order.setStatus(PaymentOrder.Status.PAID);
            order.setProviderPaymentId(paymentId);
            tx.ifPresent(t -> order.setTransactionId(t.getId()));
            order.setUpdatedAt(LocalDateTime.now());
            paymentOrderRepository.save(order);

            auditService.log(order.getUser().getId(), "ADD_MONEY_COMPLETED", "PaymentOrder", order.getId(),
                    "Credited " + order.getCreditAmount().toPlainString() + " " + order.getCreditCurrency()
                            + " (Razorpay payment " + paymentId + ")", httpReq);
        }
        return new PaymentResultResponse(order.getProviderOrderId(), order.getStatus().name(),
                order.getCreditAmount(), order.getCreditCurrency(), order.getTransactionId());
    }

    private BigDecimal toAccountCurrency(BigDecimal amountInr, String accountCurrency) {
        if ("INR".equalsIgnoreCase(accountCurrency)) {
            return amountInr;
        }
        if ("USD".equalsIgnoreCase(accountCurrency)) {
            BigDecimal usd = amountInr.divide(inrPerUsd, 2, RoundingMode.DOWN);
            if (usd.signum() <= 0) {
                throw new PaymentException(HttpStatus.BAD_REQUEST, "Amount is too small");
            }
            return usd;
        }
        throw new PaymentException(HttpStatus.BAD_REQUEST, "Add money supports INR and USD accounts only");
    }
}
