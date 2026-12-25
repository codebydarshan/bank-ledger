package com.bankledger.platform;

import org.springframework.http.HttpStatus;

/** The error codes this API documents, each with its HTTP status and title. */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "The request is not valid"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Login is required"),
    ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "Account not found");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    HttpStatus status() {
        return status;
    }

    String title() {
        return title;
    }
}
