package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The test holds a lock itself, so nothing here depends on lucky timing. */
class LockTest extends PaymentTest {

    private static final String ME = "local-test-user";

    @Autowired
    private TransactionTemplate transaction;

    /** Account numbers, in the order of their IDs. */
    private String lower;
    private String higher;

    @BeforeEach
    void openAccounts() {
        List<String> numbers = jdbc.sql("SELECT account_number FROM accounts WHERE account_number IN (?, ?) ORDER BY id")
                .params(saveAccountOwnedBy(ME), saveAccountOwnedBy(ME)).query(String.class).list();
        lower = numbers.getFirst();
        higher = numbers.getLast();
        deposit(lower, 10_000);
        deposit(higher, 10_000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void cashGivesUpOnABusyAccount(String path) {
        transaction.executeWithoutResult(status -> {
            lock(lower);
            expectBusy(post(path, "teller",
                    "{\"accountNumber\": \"%s\", \"amountCents\": 100}".formatted(lower)));
        });
        assertNothingMoved();
    }

    @Test
    void transferGivesUpWhenEitherAccountIsBusy() {
        for (String busy : List.of(lower, higher)) {
            transaction.executeWithoutResult(status -> {
                lock(busy);
                expectBusy(transfer(lower, higher));
            });
        }
        assertNothingMoved();
    }

    /** While waiting for the lower ID, a transfer must not already hold the higher one. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void lowerIdIsAlwaysLockedFirst(boolean lowerSends) throws Exception {
        var reply = transaction.execute(status -> {
            lock(lower);
            var sent = CompletableFuture.supplyAsync(
                    () -> lowerSends ? transfer(lower, higher) : transfer(higher, lower));
            waitUntilBlocked();
            jdbc.sql("SELECT id FROM accounts WHERE account_number = ? FOR NO KEY UPDATE NOWAIT")
                    .param(higher).query(UUID.class).single();
            return sent;
        });
        reply.get(10, TimeUnit.SECONDS).expectStatus().isCreated();
    }

    /** The test locks in the wrong order on purpose, so PostgreSQL has to cancel the transfer. */
    @Test
    void transferSucceedsAfterARealDeadlock() throws Exception {
        long before = deadlocks();
        var reply = transaction.execute(status -> {
            lock(higher);
            var sent = CompletableFuture.supplyAsync(() -> transfer(lower, higher));
            waitUntilBlocked();
            lock(lower);
            return sent;
        });
        reply.get(10, TimeUnit.SECONDS).expectStatus().isCreated();

        assertThat(balance(lower)).isEqualTo(9900);
        assertThat(balance(higher)).isEqualTo(10_100);
        assertThat(countLines(higher)).isEqualTo(2);
        for (int i = 0; i < 100 && deadlocks() == before; i++) {
            pause();
        }
        assertThat(deadlocks()).as("PostgreSQL's deadlock counter").isGreaterThan(before);
    }

    private RestTestClient.ResponseSpec transfer(String from, String to) {
        return post("transfers", null, """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": 100}
                """.formatted(idOf(from), to));
    }

    private void lock(String number) {
        jdbc.sql("SELECT id FROM accounts WHERE account_number = ? FOR NO KEY UPDATE").param(number)
                .query(UUID.class).single();
    }

    private void waitUntilBlocked() {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (jdbc.sql("""
                SELECT count(*) FROM pg_stat_activity
                WHERE datname = current_database() AND wait_event_type = 'Lock'
                """).query(Long.class).single() == 0) {
            assertThat(System.nanoTime()).as("the transfer should be waiting for a lock").isLessThan(deadline);
            pause();
        }
    }

    private long deadlocks() {
        return asOwner().sql("SELECT deadlocks FROM pg_stat_database WHERE datname = current_database()")
                .query(Long.class).single();
    }

    private static void pause() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expectBusy(RestTestClient.ResponseSpec response) {
        response.expectHeader().valueEquals("Retry-After", "1");
        expectRefused(response, 503, "BUSY");
    }

    private void assertNothingMoved() {
        assertThat(balance(lower)).isEqualTo(10_000);
        assertThat(balance(higher)).isEqualTo(10_000);
        assertThat(countLines(lower)).isEqualTo(1);
        assertThat(countLines(higher)).isEqualTo(1);
    }
}
