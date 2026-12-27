package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.bankledger.DatabaseTest;
import com.bankledger.posting.Money;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Shared tools for tests that move money. */
@ActiveProfiles("local")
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
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @AfterEach
    void everyBalanceMatchesTheLedger() {
        assertThat(jdbc.sql("""
                SELECT count(*) FROM accounts a
                WHERE a.kind = 'CUSTOMER' AND a.balance_cents <> (
                    SELECT coalesce(sum(CASE l.direction WHEN 'CREDIT' THEN l.amount_cents
                                                         ELSE -l.amount_cents END), 0)
                    FROM ledger_entries l WHERE l.account_id = a.id)
                """).query(Long.class).single()).isZero();
    }

    RestTestClient.ResponseSpec post(String path, String testUser, String body) {
        var request = client.post().uri("/api/v1/" + path).contentType(MediaType.APPLICATION_JSON);
        if (testUser != null) {
            request.header("X-Test-User", testUser);
        }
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

    void freeze(String number) {
        jdbc.sql("UPDATE accounts SET status = 'FROZEN' WHERE account_number = ?").param(number).update();
    }

    void deposit(String number, long cents) {
        service.deposit("local-test-teller", number, new Money(cents), null);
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
