package com.bankledger.payment;

import java.util.function.Supplier;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.SqlState;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    <T> T run(Supplier<T> payment) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return payment.get();
            } catch (RuntimeException e) {
                String state = SqlState.of(e);
                if (SqlState.LOCK_TIMEOUT.equals(state)) {
                    throw busy();
                }
                if (!SqlState.DEADLOCK.equals(state)) {
                    throw e;
                }
                log.warn("Deadlock on attempt {} of {}", attempt, MAX_ATTEMPTS);
            }
        }
        throw busy();
    }

    private static ApiException busy() {
        return new ApiException(ErrorCode.BUSY, "The account is busy. Nothing was changed. Try again.");
    }
}
