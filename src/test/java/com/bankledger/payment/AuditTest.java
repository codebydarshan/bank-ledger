package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.client.RestTestClient;

class AuditTest extends PaymentTest {

    private static final String ME = "local-test-user";
    private static final String TELLER = "local-test-teller";

    private String mine;
    private String bobs;

    @BeforeEach
    void openAccounts() {
        mine = saveAccountOwnedBy(ME);
        bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);
    }

    @Test
    void openedAccountIsRecorded() {
        var reply = post("accounts", null, "{\"type\": \"CHEQUING\"}").expectStatus().isCreated();
        UUID account = jdbc.sql("SELECT id FROM accounts WHERE owner_subject = ? ORDER BY created_at DESC LIMIT 1")
                .param(ME).query(UUID.class).single();
        assertThat(recordsOf(reply)).containsExactly(
                ME + " CUSTOMER ACCOUNT_OPENED ACCOUNT " + account + " SUCCESS -");
    }

    @Test
    void madePaymentsAreRecorded() {
        assertThat(recordsOf(transfer(newKey(), mine, bobs, 100).expectStatus().isCreated())).containsExactly(
                ME + " CUSTOMER TRANSFER_POSTED MOVEMENT " + latestEntryOf(mine) + " SUCCESS -");
        assertThat(recordsOf(cash("deposits", mine, 100).expectStatus().isCreated())).containsExactly(
                TELLER + " TELLER DEPOSIT_POSTED MOVEMENT " + latestEntryOf(mine) + " SUCCESS -");
        assertThat(recordsOf(cash("withdrawals", mine, 100).expectStatus().isCreated())).containsExactly(
                TELLER + " TELLER WITHDRAWAL_POSTED MOVEMENT " + latestEntryOf(mine) + " SUCCESS -");
    }

    @Test
    void refusedPaymentsAreRecordedWithTheReason() {
        String target = " ACCOUNT " + idOf(mine) + " REJECTED ";
        assertThat(recordsOf(transfer(newKey(), mine, bobs, 10_001))).containsExactly(
                ME + " CUSTOMER TRANSFER_REJECTED" + target + "INSUFFICIENT_FUNDS");
        assertThat(recordsOf(cash("withdrawals", mine, 10_001))).containsExactly(
                TELLER + " TELLER WITHDRAWAL_REJECTED" + target + "INSUFFICIENT_FUNDS");
        freeze(mine);
        assertThat(recordsOf(cash("deposits", mine, 100))).containsExactly(
                TELLER + " TELLER DEPOSIT_REJECTED" + target + "ACCOUNT_FROZEN");
    }

    @Test
    void repeatedRequestIsRecordedOnlyOnce() {
        String key = newKey();
        assertThat(recordsOf(transfer(key, mine, bobs, 100))).hasSize(1);
        assertThat(recordsOf(transfer(key, mine, bobs, 100).expectStatus().isCreated())).isEmpty();
        assertThat(recordsOf(transfer(key, mine, bobs, 200))).isEmpty();
    }

    @Test
    void mistakesAreNotRecorded() {
        assertThat(recordsOf(transfer(newKey(), mine, bobs, 0).expectStatus().isBadRequest())).isEmpty();
        assertThat(recordsOf(transfer(newKey(), bobs, mine, 100).expectStatus().isNotFound())).isEmpty();
        assertThat(recordsOf(post("deposits", null, "{\"accountNumber\": \"%s\", \"amountCents\": 1}".formatted(mine))
                .expectStatus().isForbidden())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE audit_log SET outcome = 'SUCCESS'", "DELETE FROM audit_log", "TRUNCATE audit_log"
    })
    void recordsCannotBeChangedByTheServiceOrTheOwner(String sql) {
        assertThat(databaseErrorFrom(() -> jdbc.sql(sql).update()).getSQLState()).isEqualTo(PERMISSION_DENIED);
        assertThat(databaseErrorFrom(() -> asOwner().sql(sql).update()).getMessage())
                .contains("history cannot be changed");
    }

    @ParameterizedTest
    @CsvSource({
            "audit_log_outcome_valid,             MAYBE,",
            "audit_log_reason_only_when_rejected, REJECTED,",
            "audit_log_reason_only_when_rejected, SUCCESS, ACCOUNT_FROZEN"
    })
    void contradictoryRecordIsRefused(String rule, String outcome, String reason) {
        assertThat(databaseErrorFrom(() -> jdbc.sql("""
                INSERT INTO audit_log (actor_subject, actor_role, action, target_type, target_id,
                                       outcome, reason_code, correlation_id)
                VALUES ('test', 'TELLER', 'TEST', 'ACCOUNT', 'x', ?, ?, gen_random_uuid())
                """).params(outcome, reason).update()).getMessage()).contains(rule);
    }

    /** The audit records of one request, found by the ID in its reply. */
    private List<String> recordsOf(RestTestClient.ResponseSpec response) {
        String id = response.returnResult(String.class).getResponseHeaders().getFirst("X-Correlation-Id");
        return jdbc.sql("""
                SELECT concat_ws(' ', actor_subject, actor_role, action, target_type, target_id, outcome,
                                 coalesce(reason_code, '-'))
                FROM audit_log WHERE correlation_id = CAST(? AS uuid)
                """).param(id).query(String.class).list();
    }

    private String latestEntryOf(String number) {
        return jdbc.sql("""
                SELECT journal_entry_id::text FROM ledger_entries
                WHERE account_id = CAST(? AS uuid) ORDER BY id DESC LIMIT 1
                """).param(idOf(number)).query(String.class).single();
    }

    private RestTestClient.ResponseSpec transfer(String key, String from, String to, long cents) {
        return post("transfers", null, key, """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": %d}
                """.formatted(idOf(from), to, cents));
    }

    private RestTestClient.ResponseSpec cash(String path, String number, long cents) {
        return post(path, "teller", "{\"accountNumber\": \"%s\", \"amountCents\": %d}".formatted(number, cents));
    }
}
