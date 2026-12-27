package com.bankledger.platform;

import java.sql.SQLException;

import org.springframework.core.NestedExceptionUtils;

/** PostgreSQL's own error codes, which are more exact than Spring's exception types. */
public final class SqlState {

    public static final String DEADLOCK = "40P01";
    public static final String LOCK_TIMEOUT = "55P03";

    private SqlState() {
    }

    /** The code behind this error, or null if it did not come from the database. */
    public static String of(Throwable error) {
        return NestedExceptionUtils.getMostSpecificCause(error) instanceof SQLException cause
                ? cause.getSQLState() : null;
    }
}
