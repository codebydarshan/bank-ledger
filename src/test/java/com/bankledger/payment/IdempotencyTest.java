package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import com.bankledger.payment.PaymentController.TransferRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

class IdempotencyTest extends PaymentTest {

    private static final String ME = "local-test-user";
    private static final String REPLAYED = "Idempotent-Replayed";
    private static final String UNKNOWN_NUMBER = "099999999999";

    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private JsonMapper json;

    private final String key = newKey();
    private String mine;
    private String bobs;

    @BeforeEach
    void openAccounts() {
        mine = saveAccountOwnedBy(ME);
        bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);
    }

    /** The customer who presses "Send" twice. */
    @Test
    void repeatedTransferMovesMoneyOnceAndGetsTheSameReply() {
        var first = transfer(key, mine, bobs, 4000, "rent")
                .expectStatus().isCreated().expectHeader().doesNotExist(REPLAYED)
                .returnResult(MovementResponse.class);
        var second = transfer(key, mine, bobs, 4000, "rent")
                .expectStatus().isCreated().expectHeader().valueEquals(REPLAYED, "true")
                .returnResult(MovementResponse.class);

        assertThat(second.getResponseBody()).isEqualTo(first.getResponseBody());
        assertThat(second.getResponseHeaders().getFirst(HttpHeaders.LOCATION))
                .isEqualTo(first.getResponseHeaders().getFirst(HttpHeaders.LOCATION)).isNotNull();
        assertBalances(6000, 4000);
        assertThat(savedEntryId()).isEqualTo(first.getResponseBody().id());
    }

    @ParameterizedTest
    @CsvSource({"deposits, 11000", "withdrawals, 9000"})
    void repeatedCashMovesOnce(String path, long balance) {
        cash(path, key, mine, 1000).expectStatus().isCreated().expectHeader().doesNotExist(REPLAYED);
        cash(path, key, mine, 1000).expectStatus().isCreated().expectHeader().valueEquals(REPLAYED, "true");
        assertThat(balance(mine)).isEqualTo(balance);
    }

    @Test
    void newKeyIsANewPayment() {
        transfer(newKey(), mine, bobs, 4000, "rent").expectStatus().isCreated();
        transfer(newKey(), mine, bobs, 4000, "rent").expectStatus().isCreated();
        assertBalances(2000, 8000);
    }

    @Test
    void refusedTransferStaysRefusedAfterMoneyArrives() {
        refused(transfer(key, mine, bobs, 10_001, null), "INSUFFICIENT_FUNDS", false);
        deposit(mine, 5000);

        refused(transfer(key, mine, bobs, 10_001, null), "INSUFFICIENT_FUNDS", true);
        assertBalances(15_000, 0);
        assertThat(savedEntryId()).isNull();
        transfer(newKey(), mine, bobs, 10_001, null).expectStatus().isCreated();
    }

    @Test
    void otherRefusalsAreSavedToo() {
        String same = newKey();
        refused(transfer(same, mine, mine, 100, null), "SAME_ACCOUNT", false);
        refused(transfer(same, mine, mine, 100, null), "SAME_ACCOUNT", true);

        String unknown = newKey();
        refused(transfer(unknown, mine, UNKNOWN_NUMBER, 100, null), "DESTINATION_UNAVAILABLE", false);
        refused(transfer(unknown, mine, UNKNOWN_NUMBER, 100, null), "DESTINATION_UNAVAILABLE", true);

        String frozen = newKey();
        String frozenCash = newKey();
        freeze(mine);
        refused(transfer(frozen, mine, bobs, 100, null), "ACCOUNT_FROZEN", false);
        refused(cash("deposits", frozenCash, mine, 100), "ACCOUNT_FROZEN", false);
        jdbc.sql("UPDATE accounts SET status = 'ACTIVE' WHERE account_number = ?").param(mine).update();
        refused(transfer(frozen, mine, bobs, 100, null), "ACCOUNT_FROZEN", true);
        refused(cash("deposits", frozenCash, mine, 100), "ACCOUNT_FROZEN", true);
        assertBalances(10_000, 0);
    }

    @ParameterizedTest
    @CsvSource({"3999, rent", "4000, other", "4000, ", "4000, null"})
    void sameKeyForAnotherRequestIsRefused(long cents, String description) {
        transfer(key, mine, bobs, 4000, "rent").expectStatus().isCreated();
        refused(transfer(key, mine, bobs, cents, description), "IDEMPOTENCY_KEY_REUSED", false);
        assertBalances(6000, 4000);
    }

    @Test
    void sameKeyForAnotherAccountOrOperationIsRefused() {
        transfer(key, mine, bobs, 4000, "rent").expectStatus().isCreated();
        refused(transfer(key, mine, UNKNOWN_NUMBER, 4000, "rent"), "IDEMPOTENCY_KEY_REUSED", false);
        String other = saveAccountOwnedBy(ME);
        refused(transfer(key, other, bobs, 4000, "rent"), "IDEMPOTENCY_KEY_REUSED", false);

        String cashKey = newKey();
        cash("deposits", cashKey, mine, 100).expectStatus().isCreated();
        refused(cash("withdrawals", cashKey, mine, 100), "IDEMPOTENCY_KEY_REUSED", false);
        assertBalances(6100, 4000);
    }

    @Test
    void twoUsersMayUseTheSameKey() {
        transfer(key, mine, bobs, 4000, null).expectStatus().isCreated();
        cash("deposits", key, mine, 1000).expectStatus().isCreated().expectHeader().doesNotExist(REPLAYED);
        assertBalances(7000, 4000);
    }

    /** 400, 403 and 404 are not saved, so a corrected request may use the same key. */
    @Test
    void mistakesDoNotUseUpTheKey() {
        transfer(key, mine, bobs, 0, null).expectStatus().isBadRequest();
        transfer(key, bobs, mine, 100, null).expectStatus().isNotFound();
        transfer(key, mine, bobs, 100, null).expectStatus().isCreated();

        String cashKey = newKey();
        cash("deposits", cashKey, UNKNOWN_NUMBER, 100).expectStatus().isNotFound();
        cash("deposits", cashKey, saveAccountOwnedBy("local-test-teller"), 100).expectStatus().isForbidden();
        cash("deposits", cashKey, mine, 100).expectStatus().isCreated();
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals", "transfers"})
    void keyIsRequired(String path) {
        for (String missing : new String[] {null, " "}) {
            var reply = path.equals("transfers") ? transfer(missing, mine, bobs, 100, null)
                    : cash(path, missing, mine, 100);
            expectRefused(reply, 400, "IDEMPOTENCY_KEY_MISSING");
        }
        assertBalances(10_000, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"123456789012345", "has a space in it", "under_score_16chr", "\"1234567890123456",
            "\"\"", "\"", "12345678901234567890123456789012345678901234567890123456789012345"})
    void badKeyIsRefused(String badKey) {
        expectRefused(transfer(badKey, mine, bobs, 100, null), 400, "IDEMPOTENCY_KEY_INVALID");
        assertBalances(10_000, 0);
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 64})
    void keyLimitsAreInclusiveAndQuotesDoNotMatter(int length) {
        String exact = (newKey() + newKey()).substring(0, length);
        transfer(exact, mine, bobs, 100, null).expectStatus().isCreated();
        transfer("\"" + exact + "\"", mine, bobs, 100, null)
                .expectStatus().isCreated().expectHeader().valueEquals(REPLAYED, "true");
        assertBalances(9900, 100);
    }

    /** The test holds the key itself, like a first request that has not finished yet. */
    @Test
    void sameRequestStillRunningIsRefusedAndCanBeTriedAgain() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.sql("INSERT INTO idempotency_keys (subject, idempotency_key, request_hash) VALUES (?, ?, 'x')")
                    .params(ME, key).update();
            expectRefused(transfer(key, mine, bobs, 100, null), 409, "REQUEST_IN_PROGRESS");
        });
        transfer(key, mine, bobs, 100, null).expectStatus().isCreated();
    }

    @Test
    void busyAccountDoesNotUseUpTheKey() {
        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM accounts WHERE account_number = ? FOR NO KEY UPDATE").param(mine)
                    .query(UUID.class).single();
            expectRefused(transfer(key, mine, bobs, 100, null), 503, "BUSY");
        });
        transfer(key, mine, bobs, 100, null).expectStatus().isCreated();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE FROM idempotency_keys", "TRUNCATE idempotency_keys",
            "UPDATE idempotency_keys SET request_hash = 'x'", "UPDATE idempotency_keys SET subject = 'x'"
    })
    void serviceCannotForgetOrChangeAKey(String sql) {
        assertThat(databaseErrorFrom(() -> jdbc.sql(sql).update()).getSQLState()).isEqualTo(PERMISSION_DENIED);
    }

    private RestTestClient.ResponseSpec transfer(String key, String from, String to, long cents, String description) {
        return post("transfers", null, key, json.writeValueAsString(
                new TransferRequest(UUID.fromString(idOf(from)), to, cents, description)));
    }

    private RestTestClient.ResponseSpec cash(String path, String key, String number, long cents) {
        return post(path, "teller", key,
                "{\"accountNumber\": \"%s\", \"amountCents\": %d}".formatted(number, cents));
    }

    private static void refused(RestTestClient.ResponseSpec response, String code, boolean replayed) {
        if (replayed) {
            response.expectHeader().valueEquals(REPLAYED, "true");
        } else {
            response.expectHeader().doesNotExist(REPLAYED);
        }
        expectRefused(response, 422, code);
    }

    private void assertBalances(long mineCents, long bobsCents) {
        assertThat(balance(mine)).isEqualTo(mineCents);
        assertThat(balance(bobs)).isEqualTo(bobsCents);
    }

    private UUID savedEntryId() {
        return jdbc.sql("SELECT journal_entry_id FROM idempotency_keys WHERE subject = ? AND idempotency_key = ?")
                .params(ME, key).query(UUID.class).optional().orElse(null);
    }
}
