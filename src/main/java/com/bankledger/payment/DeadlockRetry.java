package com.bankledger.payment;

import java.sql.SQLException;
import java.util.function.Supplier;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Component;

/**
 * Runs a payment again if PostgreSQL cancelled it because of a deadlock. This is safe, because a
 * cancelled transaction saved nothing. It must stay outside the transaction: each attempt
 * needs a new one.
 */
@Component
class DeadlockRetry {

    private static final Logger log = LoggerFactory.getLogger(DeadlockRetry.class);

    private static final int MAX_ATTEMPTS = 3;
    private static final String DEADLOCK = "40P01";
    private static final String LOCK_TIMEOUT = "55P03";

    <T> T run(Supplier<T> payment) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return payment.get();
            } catch (RuntimeException e) {
                String state = sqlState(e);
                if (LOCK_TIMEOUT.equals(state)) {
                    throw busy();
                }
                if (!DEADLOCK.equals(state)) {
                    throw e;
                }
                log.warn("Deadlock on attempt {} of {}", attempt, MAX_ATTEMPTS);
            }
        }
        throw busy();
    }

    private static String sqlState(RuntimeException e) {
        return NestedExceptionUtils.getMostSpecificCause(e) instanceof SQLException cause
                ? cause.getSQLState() : null;
    }

    private static ApiException busy() {
        return new ApiException(ErrorCode.BUSY, "The account is busy. Nothing was changed. Try again.");
    }
}
