package com.bankledger.payment;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.bankledger.DatabaseTest;
import com.bankledger.TestLogin;
import com.bankledger.idempotency.IdempotentRequest;
import com.bankledger.posting.Money;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Shared tools for tests that move money. */
abstract class PaymentTest extends DatabaseTest {

    @Value("${local.server.port}")
    private int port;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PaymentService service;

    RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .defaultHeader("Authorization", TestLogin.as(null)).build();
    }

    @AfterEach
    void ledgerStillReconciles() {
        client.get().uri("/api/v1/admin/reconciliation").header("Authorization", TestLogin.as("admin")).exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.balanced").isEqualTo(true);
    }

    /** Each call uses a new key, so it counts as a new payment. */
    RestTestClient.ResponseSpec post(String path, String testUser, String body) {
        return post(path, testUser, newKey(), body);
    }

    RestTestClient.ResponseSpec post(String path, String testUser, String key, String body) {
        var request = client.post().uri("/api/v1/" + path).contentType(MediaType.APPLICATION_JSON);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        request.header("Authorization", TestLogin.as(testUser));
        return request.body(body).exchange();
    }

    static void expectRefused(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus().isEqualTo(status)
                .expectBody().jsonPath("$.code").isEqualTo(code);
    }

    String saveAccountOwnedBy(String owner) {
        String number = Long.toString(
                ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L));
        jdbc.sql("""
                INSERT INTO accounts
                    (id, account_number, kind, owner_subject, type, currency, status, balance_cents)
                VALUES (?, ?, 'CUSTOMER', ?, 'CHEQUING', 'CAD', 'ACTIVE', 0)
                """).params(UUID.randomUUID(), number, owner).update();
        return number;
    }

    long balance(String number) {
        return jdbc.sql("SELECT balance_cents FROM accounts WHERE account_number = ?").param(number)
                .query(Long.class).single();
    }

    long countLines(String number) {
        return jdbc.sql("""
                SELECT count(*) FROM ledger_entries l JOIN accounts a ON a.id = l.account_id
                WHERE a.account_number = ?
                """).param(number).query(Long.class).single();
    }

    /** Such as "SYSTEM DEBIT 5000 -, CUSTOMER CREDIT 5000 5000", in the order they were written. */
    String linesOfLatestEntry(String number) {
        return jdbc.sql("""
                SELECT string_agg(concat_ws(' ', a.kind, l.direction, l.amount_cents,
                                            coalesce(l.balance_after_cents::text, '-')), ', ' ORDER BY l.id)
                FROM ledger_entries l JOIN accounts a ON a.id = l.account_id
                WHERE l.journal_entry_id = (
                    SELECT l2.journal_entry_id FROM ledger_entries l2 JOIN accounts a2 ON a2.id = l2.account_id
                    WHERE a2.account_number = ? ORDER BY l2.id DESC LIMIT 1)
                """).param(number).query(String.class).single();
    }

    /** The audit records of one request, found by the ID in its reply. */
    List<String> recordsOf(RestTestClient.ResponseSpec response) {
        String id = response.returnResult(String.class).getResponseHeaders().getFirst("X-Correlation-Id");
        return jdbc.sql("""
                SELECT concat_ws(' ', actor_subject, actor_role, action, target_type, target_id, outcome,
                                 coalesce(reason_code, '-'))
                FROM audit_log WHERE correlation_id = CAST(? AS uuid)
                """).param(id).query(String.class).list();
    }

    void freeze(String number) {
        jdbc.sql("UPDATE accounts SET status = 'FROZEN' WHERE account_number = ?").param(number).update();
    }

    void deposit(String number, long cents) {
        depositId(number, cents);
    }

    UUID depositId(String number, long cents) {
        return service.deposit(newRequest("local-test-teller"), number, new Money(cents), null)
                .movementOrThrow().id();
    }

    /** Sends as any customer, not only the test user. */
    UUID transferAs(String customer, String from, String to, long cents, String description) {
        return service.transfer(newRequest(customer), UUID.fromString(idOf(from)), to, new Money(cents), description)
                .movementOrThrow().id();
    }

    static String newKey() {
        return UUID.randomUUID().toString();
    }

    static IdempotentRequest newRequest(String subject) {
        return IdempotentRequest.of(subject, newKey(), "test");
    }

    /** The whole error, without the correlation ID and address, which always differ. */
    static String refusal(RestTestClient.ResponseSpec response, int status) {
        String body = response.expectStatus().isEqualTo(status)
                .expectBody(String.class).returnResult().getResponseBody();
        return body.replaceAll("\"(correlationId|instance)\":\"[^\"]*\"", "");
    }

    String idOf(String number) {
        return jdbc.sql("SELECT id::text FROM accounts WHERE account_number = ?").param(number)
                .query(String.class).single();
    }
}
