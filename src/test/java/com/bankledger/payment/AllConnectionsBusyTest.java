package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import com.bankledger.TestLogin;

import com.zaxxer.hikari.HikariDataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.client.RestTestClient;

/** The test takes every database connection itself, so nothing here depends on lucky timing. */
class AllConnectionsBusyTest extends PaymentTest {

    @Autowired
    private HikariDataSource pool;

    @Test
    void requestsSoonGetBusyAndCanBeRepeated() throws SQLException {
        String mine = saveAccountOwnedBy(TestLogin.CUSTOMER);
        String bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);
        String id = idOf(mine);
        String key = newKey();
        String transfer = """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": 100}
                """.formatted(id, bobs);

        long start = System.nanoTime();
        // One of each kind: plain SQL that moves money, JPA, a status change and a long read.
        List<RestTestClient.ResponseSpec> replies = whileAllConnectionsAreTaken(List.of(
                () -> post("transfers", null, key, transfer),
                () -> post("accounts", null, "{\"type\": \"SAVINGS\"}"),
                () -> get("accounts/" + id, null),
                () -> post("accounts/" + id + "/freeze", "admin", "{\"reason\": \"test\"}"),
                () -> get("admin/reconciliation", "admin")));
        Duration waited = Duration.ofNanos(System.nanoTime() - start);

        for (var reply : replies) {
            reply.expectHeader().valueEquals("Retry-After", "1");
            expectRefused(reply, 503, "BUSY");
        }
        assertThat(waited).isBetween(Duration.ofMillis(2900), Duration.ofSeconds(10));
        assertThat(balance(mine)).isEqualTo(10_000);

        post("transfers", null, key, transfer).expectStatus().isCreated()
                .expectHeader().doesNotExist("Idempotent-Replayed");
        assertThat(balance(mine)).isEqualTo(9_900);
    }

    private List<RestTestClient.ResponseSpec> whileAllConnectionsAreTaken(
            List<Supplier<RestTestClient.ResponseSpec>> requests) throws SQLException {
        List<Connection> taken = new ArrayList<>();
        try (var threads = Executors.newFixedThreadPool(requests.size())) {
            for (int i = 0; i < pool.getMaximumPoolSize(); i++) {
                taken.add(pool.getConnection());
            }
            return requests.stream().map(request -> CompletableFuture.supplyAsync(request, threads)).toList()
                    .stream().map(CompletableFuture::join).toList();
        } finally {
            for (Connection connection : taken) {
                connection.close();
            }
        }
    }

    private RestTestClient.ResponseSpec get(String path, String testUser) {
        return client.get().uri("/api/v1/" + path)
                .headers(headers -> headers.set("Authorization", TestLogin.as(testUser))).exchange();
    }
}
