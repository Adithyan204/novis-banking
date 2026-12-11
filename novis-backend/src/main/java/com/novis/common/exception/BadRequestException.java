package com.novis.common.exception;

/** A request that is well-formed but not allowed, e.g. a transfer to the same account. Returns 400. */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
