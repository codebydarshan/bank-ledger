package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import com.bankledger.TestLogin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Who may see what, and which attempts are recorded. */
class AccessTest extends PaymentTest {

    private static final String ME = "local-test-user";
    private static final String SETTLEMENT = "00000000-0000-0000-0000-000000000001";

    private String mine;
    private String bobs;
    private UUID bobsTransfer;

    @BeforeEach
    void openAccounts() {
        mine = saveAccountOwnedBy(ME);
        bobs = saveAccountOwnedBy("bob");
        deposit(bobs, 10_000);
        bobsTransfer = transferAs("bob", bobs, saveAccountOwnedBy("carol"), 100, "private");
    }

    @Test
    void adminSeesEveryonesAccountsHistoryAndTransfers() {
        get("accounts/" + idOf(bobs), "admin").expectStatus().isOk()
                .expectBody().jsonPath("$.balanceCents").isEqualTo(9900);
        get("accounts/" + idOf(bobs) + "/entries", "admin").expectStatus().isOk()
                .expectBody().jsonPath("$.length()").isEqualTo(2);
        get("transfers/" + bobsTransfer, "admin").expectStatus().isOk()
                .expectBody().jsonPath("$.description").isEqualTo("private");
    }

    @Test
    void adminGetsNotFoundForMissingAndSettlementAccounts() {
        for (String id : new String[] {UUID.randomUUID().toString(), SETTLEMENT}) {
            expectRefused(get("accounts/" + id, "admin"), 404, "ACCOUNT_NOT_FOUND");
            expectRefused(get("accounts/" + id + "/entries", "admin"), 404, "ACCOUNT_NOT_FOUND");
        }
        expectRefused(get("transfers/" + UUID.randomUUID(), "admin"), 404, "TRANSFER_NOT_FOUND");
    }

    @Test
    void adminMayLookButNotPay() {
        expectRefused(post("transfers", "admin", transferBody(bobs, mine)), 403, "FORBIDDEN");
    }

    @Test
    void tryingSomeoneElsesDataIsRecorded() {
        String account = ME + " CUSTOMER ACCESS_DENIED ACCOUNT " + idOf(bobs) + " REJECTED ACCOUNT_NOT_FOUND";
        assertThat(recordsOf(get("accounts/" + idOf(bobs), null).expectStatus().isNotFound()))
                .containsExactly(account);
        assertThat(recordsOf(get("accounts/" + idOf(bobs) + "/entries", null).expectStatus().isNotFound()))
                .containsExactly(account);
        assertThat(recordsOf(post("transfers", null, transferBody(bobs, mine)).expectStatus().isNotFound()))
                .containsExactly(account);
        assertThat(recordsOf(get("transfers/" + bobsTransfer, null).expectStatus().isNotFound())).containsExactly(
                ME + " CUSTOMER ACCESS_DENIED MOVEMENT " + bobsTransfer + " REJECTED TRANSFER_NOT_FOUND");
        assertThat(balance(bobs)).isEqualTo(9900);
    }

    @Test
    void theCallerCannotTellThatTheyWereRecorded() {
        String missing = UUID.randomUUID().toString();
        assertThat(refusal(get("accounts/" + idOf(bobs), null), 404))
                .isEqualTo(refusal(get("accounts/" + missing, null), 404));
        assertThat(refusal(get("transfers/" + bobsTransfer, null), 404))
                .isEqualTo(refusal(get("transfers/" + missing, null), 404));
    }

    @Test
    void missingDataAndNormalUseAreNotRecorded() {
        assertThat(recordsOf(get("accounts/" + UUID.randomUUID(), null).expectStatus().isNotFound())).isEmpty();
        assertThat(recordsOf(get("transfers/" + UUID.randomUUID(), null).expectStatus().isNotFound())).isEmpty();
        assertThat(recordsOf(get("accounts/" + idOf(mine), null).expectStatus().isOk())).isEmpty();
    }

    /** A refused source must not use up the key: the corrected request may keep it. */
    @Test
    void refusedSourceDoesNotUseUpTheKey() {
        deposit(mine, 100);
        String key = newKey();
        post("transfers", null, key, transferBody(bobs, mine)).expectStatus().isNotFound();
        post("transfers", null, key, transferBody(mine, bobs)).expectStatus().isCreated();
    }

    private String transferBody(String from, String to) {
        return """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": 100}
                """.formatted(idOf(from), to);
    }

    private RestTestClient.ResponseSpec get(String path, String testUser) {
        return client.get().uri("/api/v1/" + path).header("Authorization", TestLogin.as(testUser)).exchange();
    }
}
