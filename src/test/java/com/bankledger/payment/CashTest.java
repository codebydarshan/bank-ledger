package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.bankledger.DatabaseTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

@ActiveProfiles("local")
class CashTest extends DatabaseTest {

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private JdbcClient jdbc;

    private RestTestClient client;
    private String account;

    @BeforeEach
    void openAccount() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
        account = saveAccountOwnedBy("alice");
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

    @Test
    void depositAddsMoneyAndWritesBothLines() {
        asTeller("deposits", account, 5000)
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(6)
                .jsonPath("$.id").exists()
                .jsonPath("$.type").isEqualTo("DEPOSIT")
                .jsonPath("$.amountCents").isEqualTo(5000)
                .jsonPath("$.currency").isEqualTo("CAD")
                .jsonPath("$.description").isEqualTo("test")
                .jsonPath("$.createdAt").exists();

        assertThat(balance()).isEqualTo(5000);
        assertThat(linesOfLatestEntry()).isEqualTo("SYSTEM DEBIT 5000 -, CUSTOMER CREDIT 5000 5000");
    }

    @Test
    void withdrawalTakesMoneyAndWritesBothLines() {
        asTeller("deposits", account, 5000).expectStatus().isCreated();

        asTeller("withdrawals", account, 2000)
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.type").isEqualTo("WITHDRAWAL");

        assertThat(balance()).isEqualTo(3000);
        assertThat(linesOfLatestEntry()).isEqualTo("CUSTOMER DEBIT 2000 3000, SYSTEM CREDIT 2000 -");
    }

    @Test
    void wholeBalanceCanBeWithdrawnButNotOneCentMore() {
        asTeller("deposits", account, 5000).expectStatus().isCreated();

        expectRefused(asTeller("withdrawals", account, 5001), 422, "INSUFFICIENT_FUNDS");
        assertThat(balance()).isEqualTo(5000);
        assertThat(countLines()).isEqualTo(1);

        asTeller("withdrawals", account, 5000).expectStatus().isCreated();
        assertThat(balance()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void customerMayNotMoveCash(String path) {
        expectRefused(post(path, null, body(account, 100)), 403, "FORBIDDEN");
        assertThat(countLines()).isZero();
    }

    @Test
    void tellerMayNotOpenCustomerAccounts() {
        expectRefused(post("accounts", "teller", "{\"type\": \"CHEQUING\"}"), 403, "FORBIDDEN");
    }

    @Test
    void unknownTestUserIsRefused() {
        expectRefused(post("deposits", "admin", body(account, 100)), 401, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void tellerMayNotServeTheirOwnAccount(String path) {
        expectRefused(asTeller(path, saveAccountOwnedBy("local-test-teller"), 100), 403, "SELF_DEALING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void frozenAccountIsRefused(String path) {
        jdbc.sql("UPDATE accounts SET status = 'FROZEN' WHERE account_number = ?").param(account).update();

        expectRefused(asTeller(path, account, 100), 422, "ACCOUNT_FROZEN");
        assertThat(countLines()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "deposits,    000000000000",
            "withdrawals, 000000000000",
            "deposits,    099999999999",
            "withdrawals, 099999999999"
    })
    void settlementAndUnknownAccountsAreNotFound(String path, String number) {
        expectRefused(asTeller(path, number, 100), 404, "ACCOUNT_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"amountCents\": 0", "\"amountCents\": -5", "\"amountCents\": 40.5", "\"amountCents\": \"40\"",
            "\"amountCents\": null", "\"amountCents\": 100000001", "\"amountCents\": 99999999999999999999",
            "\"description\": \"no amount\"",
            "\"amountCents\": 40, \"balanceCents\": 1000",
            "\"amountCents\": 40, \"description\": \"bad \\u0000 character\""
    })
    void badAmountOrFieldIsRefused(String fields) {
        String body = "{\"accountNumber\": \"" + account + "\", " + fields + "}";
        expectRefused(post("deposits", "teller", body), 400, "VALIDATION_FAILED");
        expectRefused(post("withdrawals", "teller", body), 400, "VALIDATION_FAILED");
        assertThat(countLines()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "40000000000A", "4000000000011"})
    void badAccountNumberIsRefused(String number) {
        expectRefused(asTeller("deposits", number, 100), 400, "VALIDATION_FAILED");
    }

    @Test
    void limitsAreInclusive() {
        asTeller("deposits", account, 100_000_000).expectStatus().isCreated();
        post("deposits", "teller", body(account, 1, "x".repeat(140))).expectStatus().isCreated();
        expectRefused(post("deposits", "teller", body(account, 1, "x".repeat(141))), 400, "VALIDATION_FAILED");
        assertThat(balance()).isEqualTo(100_000_001);
    }

    private RestTestClient.ResponseSpec asTeller(String path, String number, long cents) {
        return post(path, "teller", body(number, cents));
    }

    private RestTestClient.ResponseSpec post(String path, String testUser, String body) {
        var request = client.post().uri("/api/v1/" + path).contentType(MediaType.APPLICATION_JSON);
        if (testUser != null) {
            request.header("X-Test-User", testUser);
        }
        return request.body(body).exchange();
    }

    private static String body(String number, long cents) {
        return body(number, cents, "test");
    }

    private static String body(String number, long cents, String description) {
        return "{\"accountNumber\": \"%s\", \"amountCents\": %d, \"description\": \"%s\"}"
                .formatted(number, cents, description);
    }

    private static void expectRefused(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus().isEqualTo(status)
                .expectBody().jsonPath("$.code").isEqualTo(code);
    }

    private String saveAccountOwnedBy(String owner) {
        String number = Long.toString(
                ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L));
        jdbc.sql("""
                INSERT INTO accounts
                    (id, account_number, kind, owner_subject, type, currency, status, balance_cents)
                VALUES (?, ?, 'CUSTOMER', ?, 'CHEQUING', 'CAD', 'ACTIVE', 0)
                """).params(UUID.randomUUID(), number, owner).update();
        return number;
    }

    private long balance() {
        return jdbc.sql("SELECT balance_cents FROM accounts WHERE account_number = ?").param(account)
                .query(Long.class).single();
    }

    private long countLines() {
        return jdbc.sql("""
                SELECT count(*) FROM ledger_entries l JOIN accounts a ON a.id = l.account_id
                WHERE a.account_number = ?
                """).param(account).query(Long.class).single();
    }

    /** Such as "SYSTEM DEBIT 5000 -, CUSTOMER CREDIT 5000 5000", in the order they were written. */
    private String linesOfLatestEntry() {
        return jdbc.sql("""
                SELECT string_agg(concat_ws(' ', a.kind, l.direction, l.amount_cents,
                                            coalesce(l.balance_after_cents::text, '-')), ', ' ORDER BY l.id)
                FROM ledger_entries l JOIN accounts a ON a.id = l.account_id
                WHERE l.journal_entry_id = (
                    SELECT l2.journal_entry_id FROM ledger_entries l2 JOIN accounts a2 ON a2.id = l2.account_id
                    WHERE a2.account_number = ? ORDER BY l2.id DESC LIMIT 1)
                """).param(account).query(String.class).single();
    }
}
