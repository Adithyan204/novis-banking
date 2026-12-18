package com.novis.common.exception;

/** The caller's login (access or refresh token) is missing, invalid or expired. Returns 401. */
public class SessionExpiredException extends RuntimeException {
    public SessionExpiredException(String message) {
        super(message);
    }
}
