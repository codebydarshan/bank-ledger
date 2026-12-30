package com.bankledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.SQLException;
import java.util.UUID;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.slf4j.MDC;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Base class for tests that need the running service and a real PostgreSQL.
 * All test classes share one container, which is removed when the test run ends.
 * The rate limits are raised, because the load tests send thousands of requests as one user.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "bankledger.rate-limit.reads-per-minute=1000000",
        "bankledger.rate-limit.changes-per-minute=1000000"
})
public abstract class DatabaseTest {

    /** PostgreSQL's code for "permission denied". */
    protected static final String PERMISSION_DENIED = "42501";

    // Used only inside the throwaway test container.
    private static final String OWNER_PASSWORD = "test-owner";
    private static final String APP_PASSWORD = "test-app";

    // Same image and same setup script as compose.yaml.
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18")
            .withDatabaseName("bankledger")
            .withEnv("LEDGER_OWNER_PASSWORD", OWNER_PASSWORD)
            .withEnv("LEDGER_APP_PASSWORD", APP_PASSWORD)
            .withCopyFileToContainer(
                    MountableFile.forHostPath("db/init/01-roles.sql"),
                    "/docker-entrypoint-initdb.d/01-roles.sql");

    static {
        POSTGRES.start();
    }

    private static final String TEST_KEYS = TestLogin.publishKey();

    // These values replace the ones from .env, so tests never touch the local database.
    @DynamicPropertySource
    static void useTestDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("LEDGER_OWNER_PASSWORD", () -> OWNER_PASSWORD);
        registry.add("LEDGER_APP_PASSWORD", () -> APP_PASSWORD);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "${test.jwk-set-uri:" + TEST_KEYS + "}");
    }

    /** Tests that call a service directly need the ID that a real request gets from the filter. */
    @BeforeEach
    void setCorrelationId() {
        MDC.put("correlationId", UUID.randomUUID().toString());
    }

    /** Connects as ledger_owner, to check things the service itself may not see. */
    protected static JdbcClient asOwner() {
        return JdbcClient.create(ownerDataSource());
    }

    protected static DriverManagerDataSource ownerDataSource() {
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), "ledger_owner", OWNER_PASSWORD);
    }

    /** Runs something PostgreSQL should refuse, and returns the error it gave. */
    protected static SQLException databaseErrorFrom(ThrowingCallable action) {
        Throwable error = catchThrowable(action);
        assertThat(error).as("PostgreSQL should have refused this").isNotNull();
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(error);
        assertThat(cause).isInstanceOf(SQLException.class);
        return (SQLException) cause;
    }
}
