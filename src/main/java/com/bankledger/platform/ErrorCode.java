package com.bankledger.platform;

import org.springframework.http.HttpStatus;

/** The error codes this API documents, each with its HTTP status and title. */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "The request is not valid"),
    IDEMPOTENCY_KEY_MISSING(HttpStatus.BAD_REQUEST, "Idempotency-Key is required"),
    IDEMPOTENCY_KEY_INVALID(HttpStatus.BAD_REQUEST, "Idempotency-Key is not valid"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Login is required"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Not allowed for your role"),
    SELF_DEALING(HttpStatus.FORBIDDEN, "Not allowed on your own account"),
    ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "Account not found"),
    TRANSFER_NOT_FOUND(HttpStatus.NOT_FOUND, "Transfer not found"),
    REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "The same request is still running"),
    INSUFFICIENT_FUNDS(HttpStatus.UNPROCESSABLE_CONTENT, "Not enough money"),
    ACCOUNT_FROZEN(HttpStatus.UNPROCESSABLE_CONTENT, "Account is frozen"),
    DESTINATION_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "Destination cannot receive money"),
    SAME_ACCOUNT(HttpStatus.UNPROCESSABLE_CONTENT, "Source and destination are the same"),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency-Key was already used"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    BUSY(HttpStatus.SERVICE_UNAVAILABLE, "Too busy right now");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    String title() {
        return title;
    }
}
