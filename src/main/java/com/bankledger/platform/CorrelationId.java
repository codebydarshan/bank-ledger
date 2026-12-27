package com.bankledger.platform;

import org.slf4j.MDC;

/** The unique ID of the current request. It is in the log, in errors and in the audit log. */
public final class CorrelationId {

    static final String KEY = "correlationId";

    private CorrelationId() {
    }

    public static String current() {
        return MDC.get(KEY);
    }
}
