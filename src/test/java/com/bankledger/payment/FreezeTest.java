package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

class FreezeTest extends PaymentTest {

    private static final String ME = "local-test-user";

    @Autowired
    private TransactionTemplate transaction;

    private String mine;
    private String bobs;

    @BeforeEach
    void openAccounts() {
        mine = saveAccountOwnedBy(ME);
        bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);
    }

    @Test
    void frozenAccountCannotMoveMoneyUntilItIsUnfrozen() {
        change("freeze", idOf(mine), "Stolen phone").expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(7)
                .jsonPath("$.id").isEqualTo(idOf(mine))
                .jsonPath("$.status").isEqualTo("FROZEN")
                .jsonPath("$.balanceCents").isEqualTo(10_000);
        expectRefused(transfer(), 422, "ACCOUNT_FROZEN");

        change("unfreeze", idOf(mine), "Phone found").expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("ACTIVE");
        transfer().expectStatus().isCreated();
    }

    @Test
    void eachChangeIsRecordedOnceWithItsReason() {
        String record = "local-test-admin ADMIN ACCOUNT_%s ACCOUNT " + idOf(mine) + " SUCCESS -";
        assertThat(recordsOf(change("freeze", idOf(mine), "Stolen phone")))
                .containsExactly(record.formatted("FROZEN"));
        assertThat(recordsOf(change("freeze", idOf(mine), "Again").expectStatus().isOk())).isEmpty();
        assertThat(recordsOf(change("unfreeze", idOf(mine), "Phone found")))
                .containsExactly(record.formatted("UNFROZEN"));
        assertThat(recordsOf(change("unfreeze", idOf(mine), "Again").expectStatus().isOk())).isEmpty();

        assertThat(jdbc.sql("SELECT note FROM audit_log WHERE target_id = ? AND actor_role = 'ADMIN' ORDER BY id")
                .param(idOf(mine)).query(String.class).list()).containsExactly("Stolen phone", "Phone found");
    }

    @ParameterizedTest
    @ValueSource(strings = {"freeze", "unfreeze"})
    void missingAndSettlementAccountsAreNotFound(String change) {
        expectRefused(change(change, UUID.randomUUID().toString(), "x"), 404, "ACCOUNT_NOT_FOUND");
        expectRefused(change(change, "00000000-0000-0000-0000-000000000001", "x"), 404, "ACCOUNT_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reason\": null}", "{\"reason\": \" \"}", "{\"reason\": \"\\u0000\"}",
            "{\"reason\": \"x\", \"balanceCents\": 1}"})
    void reasonIsRequired(String body) {
        for (String change : List.of("freeze", "unfreeze")) {
            expectRefused(post("accounts/" + idOf(mine) + "/" + change, "admin", body), 400, "VALIDATION_FAILED");
        }
    }

    @Test
    void reasonHasALimit() {
        expectRefused(change("freeze", idOf(mine), "x".repeat(141)), 400, "VALIDATION_FAILED");
        change("freeze", idOf(mine), "x".repeat(140)).expectStatus().isOk();
    }

    @Test
    void freezeGivesUpWhenTheAccountStaysBusy() {
        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM accounts WHERE account_number = ? FOR NO KEY UPDATE").param(mine)
                    .query(UUID.class).single();
            var reply = change("freeze", idOf(mine), "Stolen phone");
            reply.expectHeader().valueEquals("Retry-After", "1");
            expectRefused(reply, 503, "BUSY");
        });
        transfer().expectStatus().isCreated();
    }

    /** Once the admin gets the reply, no more money may leave, even with many payments waiting. */
    @Test
    void nothingMovesAfterTheFreezeReply() {
        var payments = IntStream.range(0, 60)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> transfer().returnResult().getStatus().value()))
                .toList();
        CompletableFuture.anyOf(payments.toArray(CompletableFuture[]::new)).join();

        change("freeze", idOf(mine), "Stolen phone").expectStatus().isOk();
        long balance = balance(mine);

        assertThat(payments.stream().map(CompletableFuture::join)).contains(201, 422).doesNotContain(500);
        assertThat(balance(mine)).isEqualTo(balance);
    }

    private RestTestClient.ResponseSpec change(String change, String accountId, String reason) {
        return post("accounts/" + accountId + "/" + change, "admin", "{\"reason\": \"" + reason + "\"}");
    }

    private RestTestClient.ResponseSpec transfer() {
        return post("transfers", null, """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": 100}
                """.formatted(idOf(mine), bobs));
    }
}
