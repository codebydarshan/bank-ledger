package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.function.Supplier;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;

import org.junit.jupiter.api.Test;
import org.springframework.dao.PessimisticLockingFailureException;

class DeadlockRetryTest {

    private final DeadlockRetry retry = new DeadlockRetry();
    private int attempts;

    @Test
    void succeedsOnTheThirdAttempt() {
        assertThat(retry.run(failing(2, databaseError("40P01")))).isEqualTo("done");
        assertThat(attempts).isEqualTo(3);
    }

    @Test
    void givesUpAfterThreeDeadlocks() {
        assertBusy(failing(3, databaseError("40P01")));
        assertThat(attempts).isEqualTo(3);
    }

    @Test
    void lockTimeoutIsNotRetried() {
        assertBusy(failing(1, databaseError("55P03")));
        assertThat(attempts).isEqualTo(1);
    }

    @Test
    void otherErrorsAreNotRetried() {
        for (RuntimeException error : new RuntimeException[] {
                databaseError("23514"), new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "no")}) {
            attempts = 0;
            assertThatThrownBy(() -> retry.run(failing(1, error))).isSameAs(error);
            assertThat(attempts).isEqualTo(1);
        }
    }

    private void assertBusy(Supplier<String> payment) {
        assertThatThrownBy(() -> retry.run(payment)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.BUSY));
    }

    private Supplier<String> failing(int times, RuntimeException error) {
        return () -> {
            if (++attempts <= times) {
                throw error;
            }
            return "done";
        };
    }

    private static RuntimeException databaseError(String state) {
        return new PessimisticLockingFailureException("test", new SQLException("test", state));
    }
}
