package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Date;
import java.util.UUID;
import java.util.function.Supplier;

import com.bankledger.TestLogin;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Replaces the raised limits of the other tests with the real ones from application.yaml. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class RateLimitTest extends PaymentTest {

    // A new user for each test, so every test starts with full limits.
    private final String user = "rate-limit-" + UUID.randomUUID();
    private final String login = TestLogin.bearer(user, "CUSTOMER");

    @Test
    void refusedPaymentMovesNothingAndCanBeRetriedWithTheSameKey() throws InterruptedException {
        String mine = saveAccountOwnedBy(user);
        String bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);
        useUp(30, 2, () -> change(login));

        String key = newKey();
        var refused = pay(key, mine, bobs);
        String wait = refused.returnResult(String.class).getResponseHeaders().getFirst("Retry-After");
        refused.expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        expectRefused(refused, 429, "RATE_LIMITED");
        assertThat(wait).isIn("1", "2");
        assertThat(balance(mine)).isEqualTo(10_000);
        assertThat(savedKeys(key)).isZero();

        Thread.sleep(Duration.ofSeconds(Long.parseLong(wait)));
        pay(key, mine, bobs).expectStatus().isCreated().expectHeader().doesNotExist("Idempotent-Replayed");
        assertThat(balance(mine)).isEqualTo(9_900);
        assertThat(balance(bobs)).isEqualTo(100);
    }

    @Test
    void readsHaveTheirOwnHigherLimit() {
        useUp(30, 2, () -> change(login));
        useUp(120, 0.5, () -> read(login));
    }

    @Test
    void oneUserCannotUseUpTheLimitOfAnother() {
        useUp(30, 2, () -> change(login));
        change(TestLogin.bearer(user + "-other", "CUSTOMER")).expectStatus().isBadRequest();
    }

    @Test
    void requestsWithTheWrongRoleCountToo() {
        useUp(30, 2, () -> change(TestLogin.bearer(user, "ADMIN")));
    }

    /** Otherwise anyone could lock a customer out by sending bad tokens with their name. */
    @Test
    void badTokensDoNotUseUpTheLimit() {
        String expired = TestLogin.bearer(claims -> claims.expirationTime(new Date(0)), user, "CUSTOMER");
        for (int i = 0; i < 40; i++) {
            change(expired).expectStatus().isUnauthorized();
        }
        change(login).expectStatus().isBadRequest();
    }

    @Test
    void healthCheckHasNoLimit() {
        for (int i = 0; i < 150; i++) {
            anonymous().get().uri("/actuator/health").exchange().expectStatus().isOk();
        }
    }

    /**
     * Sends requests until one is refused. A slow computer gets a few more through, because the
     * limit refills while the test runs.
     */
    private static void useUp(int limit, double secondsPerRefill, Supplier<RestTestClient.ResponseSpec> request) {
        long start = System.nanoTime();
        int allowed = 0;
        while (request.get().returnResult(String.class).getStatus().value() != 429) {
            allowed++;
            assertThat(allowed).as("requests allowed").isLessThan(limit * 10);
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        assertThat(allowed).isBetween(limit, limit + (int) Math.ceil(seconds / secondsPerRefill));
    }

    /** Not a valid payment, so it gets 400. It counts anyway. */
    private RestTestClient.ResponseSpec change(String authorization) {
        return send(authorization, newKey(), "{}");
    }

    private RestTestClient.ResponseSpec pay(String key, String from, String to) {
        return send(login, key, """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": 100}
                """.formatted(idOf(from), to));
    }

    private RestTestClient.ResponseSpec send(String authorization, String key, String body) {
        return anonymous().post().uri("/api/v1/transfers").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", authorization).header("Idempotency-Key", key).body(body).exchange();
    }

    private RestTestClient.ResponseSpec read(String authorization) {
        return anonymous().get().uri("/api/v1/accounts").header("Authorization", authorization).exchange();
    }

    /** Without the default login that the shared client adds. */
    private RestTestClient anonymous() {
        return client.mutate().defaultHeaders(headers -> headers.remove("Authorization")).build();
    }

    private long savedKeys(String key) {
        return jdbc.sql("SELECT count(*) FROM idempotency_keys WHERE idempotency_key = ?").param(key)
                .query(Long.class).single();
    }
}
