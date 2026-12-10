package com.novis.common.exception;

import org.springframework.http.HttpStatus;

/** Payment errors with the HTTP status to return (e.g. 400 bad amount, 503 not configured). */
public class PaymentException extends RuntimeException {
    private final HttpStatus status;

    public PaymentException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
