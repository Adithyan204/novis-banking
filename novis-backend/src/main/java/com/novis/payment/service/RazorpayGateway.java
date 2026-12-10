package com.novis.payment.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.novis.common.exception.PaymentException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal Razorpay client: creates orders and verifies signatures.
 *
 * Test mode only: live keys (rzp_live_...) are refused, because accepting real money into
 * stored balances needs an RBI licence or a licensed partner.
 */
@Component
public class RazorpayGateway {
    private static final Logger log = LoggerFactory.getLogger(RazorpayGateway.class);
    private static final String ORDERS_URL = "https://api.razorpay.com/v1/orders";

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Value("${novis.payments.razorpay.key-id:}")
    private String keyId;
    @Value("${novis.payments.razorpay.key-secret:}")
    private String keySecret;
    @Value("${novis.payments.razorpay.webhook-secret:}")
    private String webhookSecret;

    public RazorpayGateway(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** True when test keys are configured. */
    public boolean isEnabled() {
        if (isBlank(keyId) || isBlank(keySecret)) {
            return false;
        }
        if (!keyId.trim().startsWith("rzp_test_")) {
            log.warn("Razorpay is disabled: only test keys (rzp_test_...) are allowed");
            return false;
        }
        return true;
    }

    public String getKeyId() {
        return keyId == null ? "" : keyId.trim();
    }

    /** Creates a Razorpay order and returns its id (order_...). */
    public String createOrder(long amountMinor, String currency, String receipt, Map<String, String> notes) {
        requireEnabled();
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("amount", amountMinor);
            body.put("currency", currency);
            body.put("receipt", receipt);
            body.put("notes", notes);

            String auth = Base64.getEncoder().encodeToString(
                    (keyId.trim() + ":" + keySecret.trim()).getBytes(StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(URI.create(ORDERS_URL))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Basic " + auth)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                log.error("Razorpay order creation failed: HTTP {} {}", response.statusCode(), response.body());
                throw new PaymentException(HttpStatus.BAD_GATEWAY, "Payment provider rejected the order");
            }
            JsonNode json = objectMapper.readTree(response.body());
            return json.path("id").asText();
        } catch (PaymentException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PaymentException(HttpStatus.BAD_GATEWAY, "Payment provider did not respond");
        } catch (Exception e) {
            log.error("Razorpay order creation error", e);
            throw new PaymentException(HttpStatus.BAD_GATEWAY, "Payment provider did not respond");
        }
    }

    /** Verifies the signature Checkout returns: HMAC_SHA256(order_id + "|" + payment_id, key_secret). */
    public boolean isValidPaymentSignature(String orderId, String paymentId, String signature) {
        if (isBlank(orderId) || isBlank(paymentId) || isBlank(signature) || isBlank(keySecret)) {
            return false;
        }
        return constantTimeEquals(hmacSha256Hex(orderId + "|" + paymentId, keySecret.trim()), signature);
    }

    /** Verifies the X-Razorpay-Signature header of a webhook: HMAC_SHA256(raw body, webhook secret). */
    public boolean isValidWebhookSignature(String rawBody, String signature) {
        if (isBlank(webhookSecret) || rawBody == null || isBlank(signature)) {
            return false;
        }
        return constantTimeEquals(hmacSha256Hex(rawBody, webhookSecret.trim()), signature);
    }

    public boolean isWebhookConfigured() {
        return !isBlank(webhookSecret);
    }

    private void requireEnabled() {
        if (!isEnabled()) {
            throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "Add money is not configured on this server");
        }
    }

    static String hmacSha256Hex(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.trim().getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
