package com.bankledger.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

/** The connection pool reports both cases with the same exception type. Only the cause differs. */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void noFreeConnectionIsBusy() {
        assertThat(statusFor(new SQLTransientConnectionException("timed out"))).isEqualTo(503);
    }

    @Test
    void databaseThatIsDownIsAnErrorAndNotBusy() {
        assertThat(statusFor(new SQLTransientConnectionException("timed out", "08001",
                new SQLException("connection refused", "08001")))).isEqualTo(500);
    }

    private int statusFor(SQLException error) {
        return handler.unexpected(new CannotGetJdbcConnectionException("no connection", error))
                .getStatusCode().value();
    }
}
