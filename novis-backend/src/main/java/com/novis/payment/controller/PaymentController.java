package com.novis.payment.controller;

import com.novis.auth.entity.User;
import com.novis.common.response.ApiResponse;
import com.novis.payment.dto.PaymentDtos.CreateOrderRequest;
import com.novis.payment.dto.PaymentDtos.CreateOrderResponse;
import com.novis.payment.dto.PaymentDtos.PaymentConfigResponse;
import com.novis.payment.dto.PaymentDtos.PaymentResultResponse;
import com.novis.payment.dto.PaymentDtos.VerifyPaymentRequest;
import com.novis.payment.service.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping("/config")
    public ResponseEntity<ApiResponse<PaymentConfigResponse>> config() {
        return ResponseEntity.ok(ApiResponse.success(paymentService.config()));
    }

    @PostMapping("/orders")
    public ResponseEntity<ApiResponse<CreateOrderResponse>> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @AuthenticationPrincipal User user,
            HttpServletRequest httpReq) {
        CreateOrderResponse response = paymentService.createOrder(user.getId(), request, httpReq);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
    }

    @PostMapping("/verify")
    public ResponseEntity<ApiResponse<PaymentResultResponse>> verify(
            @Valid @RequestBody VerifyPaymentRequest request,
            @AuthenticationPrincipal User user,
            HttpServletRequest httpReq) {
        return ResponseEntity.ok(ApiResponse.success(paymentService.verify(user.getId(), request, httpReq)));
    }

    /** Public endpoint for Razorpay; authenticated by the X-Razorpay-Signature HMAC, not a JWT. */
    @PostMapping("/razorpay/webhook")
    public ResponseEntity<Void> webhook(
            @RequestBody String rawBody,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        paymentService.handleWebhook(rawBody, signature);
        return ResponseEntity.ok().build();
    }
}
