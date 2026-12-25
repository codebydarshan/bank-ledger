package com.bankledger.platform;

/** Thrown to refuse a request. The detail is shown to the caller, so it must hold no secrets. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String detail) {
        super(detail);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
