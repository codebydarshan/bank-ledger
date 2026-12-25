package com.bankledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;

class DatabaseSetupTest extends DatabaseTest {

    @Autowired
    private JdbcClient jdbc;

    @Value("${local.server.port}")
    private int port;

    @Test
    void serviceConnectsAsLedgerApp() {
        assertThat(jdbc.sql("SELECT current_user").query(String.class).single())
                .isEqualTo("ledger_app");
    }

    @Test
    void migrationsRunAsLedgerOwner() {
        assertThat(asOwner().sql("SELECT DISTINCT installed_by FROM flyway_schema_history")
                .query(String.class).list())
                .containsExactly("ledger_owner");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CREATE TABLE not_allowed (n INT)",
            "CREATE TEMP TABLE not_allowed (n INT)",
            "DELETE FROM flyway_schema_history"
    })
    void serviceIsRefused(String sql) {
        assertThat(databaseErrorFrom(() -> jdbc.sql(sql).update()).getSQLState())
                .isEqualTo(PERMISSION_DENIED);
    }

    @Test
    void healthIsUp() throws Exception {
        var request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/actuator/health")).build();

        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request, BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("\"status\":\"UP\"");
        }
    }
}
