package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import com.bankledger.posting.Money;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.client.RestTestClient;

class TransferTest extends PaymentTest {

    private static final String ME = "local-test-user";
    private static final String SETTLEMENT_NUMBER = "000000000000";
    private static final String SETTLEMENT_ID = "00000000-0000-0000-0000-000000000001";
    private static final String UNKNOWN_NUMBER = "099999999999";

    @Autowired
    private PaymentService service;

    private String mine;
    private String bobs;

    @BeforeEach
    void openAccounts() {
        mine = saveAccountOwnedBy(ME);
        bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);
    }

    @Test
    void transferMovesMoneyAndWritesBothLines() {
        transfer(mine, bobs, 4000)
                .expectStatus().isCreated()
                .expectHeader().valueMatches("Location", "/api/v1/transfers/[0-9a-f-]{36}")
                .expectBody()
                .jsonPath("$.length()").isEqualTo(6)
                .jsonPath("$.id").exists()
                .jsonPath("$.type").isEqualTo("TRANSFER")
                .jsonPath("$.amountCents").isEqualTo(4000)
                .jsonPath("$.currency").isEqualTo("CAD")
                .jsonPath("$.description").isEqualTo("rent")
                .jsonPath("$.createdAt").exists();

        assertThat(balance(mine)).isEqualTo(6000);
        assertThat(balance(bobs)).isEqualTo(4000);
        assertThat(linesOfLatestEntry(mine)).isEqualTo("CUSTOMER DEBIT 4000 6000, CUSTOMER CREDIT 4000 4000");
    }

    @Test
    void customerMayTransferBetweenTheirOwnAccounts() {
        String savings = saveAccountOwnedBy(ME);
        transfer(mine, savings, 4000).expectStatus().isCreated();
        assertThat(balance(savings)).isEqualTo(4000);
    }

    @Test
    void wholeBalanceCanBeSentButNotOneCentMore() {
        expectNothingMoved(transfer(mine, bobs, 10_001), 422, "INSUFFICIENT_FUNDS");

        transfer(mine, bobs, 10_000).expectStatus().isCreated();
        assertThat(balance(mine)).isZero();
        assertThat(balance(bobs)).isEqualTo(10_000);
    }

    @Test
    void tellerMayNotTransfer() {
        expectNothingMoved(post("transfers", "teller", body(idOf(mine), bobs, "100")), 403, "FORBIDDEN");
    }

    @Test
    void unknownUserIsRefused() {
        expectNothingMoved(post("transfers", "admin", body(idOf(mine), bobs, "100")), 401, "UNAUTHENTICATED");
        expectRefused(view(UUID.randomUUID(), "admin"), 401, "UNAUTHENTICATED");
    }

    @Test
    void sourceMustBelongToTheCaller() {
        deposit(bobs, 500);
        String someoneElses = refusal(post("transfers", null, body(idOf(bobs), mine, "100")), 404);
        String missing = refusal(post("transfers", null, body(UUID.randomUUID().toString(), mine, "100")), 404);
        String settlement = refusal(post("transfers", null, body(SETTLEMENT_ID, mine, "100")), 404);

        assertThat(someoneElses).contains("ACCOUNT_NOT_FOUND").isEqualTo(missing).isEqualTo(settlement);
        assertThat(balance(bobs)).isEqualTo(500);
        assertThat(balance(mine)).isEqualTo(10_000);
    }

    /** The second amount is more than the sender has: even then the answers must be the same. */
    @ParameterizedTest
    @ValueSource(longs = {100, 10_001})
    void missingFrozenAndSettlementDestinationsLookTheSame(long cents) {
        freeze(bobs);

        String frozen = refusal(transfer(mine, bobs, cents), 422);
        assertThat(frozen).contains("DESTINATION_UNAVAILABLE");
        assertThat(refusal(transfer(mine, UNKNOWN_NUMBER, cents), 422)).isEqualTo(frozen);
        assertThat(refusal(transfer(mine, SETTLEMENT_NUMBER, cents), 422)).isEqualTo(frozen);
        assertNothingMoved();
    }

    @Test
    void frozenSourceLearnsNothingAboutTheDestinationEither() {
        freeze(mine);
        freeze(bobs);
        assertThat(refusal(transfer(mine, bobs, 100), 422))
                .isEqualTo(refusal(transfer(mine, UNKNOWN_NUMBER, 100), 422));
    }

    @Test
    void frozenSourceIsRefused() {
        freeze(mine);
        expectNothingMoved(transfer(mine, bobs, 100), 422, "ACCOUNT_FROZEN");
    }

    @Test
    void sameAccountIsRefused() {
        expectNothingMoved(transfer(mine, mine, 100), 422, "SAME_ACCOUNT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "40.5", "\"40\"", "null", "100000001", "99999999999999999999"})
    void badAmountIsRefused(String amount) {
        expectNothingMoved(post("transfers", null, body(idOf(mine), bobs, amount)), 400, "VALIDATION_FAILED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "40000000000A", "4000000000011"})
    void badDestinationNumberIsRefused(String number) {
        expectNothingMoved(transfer(mine, number, 100), 400, "VALIDATION_FAILED");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"destinationAccountNumber\": \"%2$s\", \"amountCents\": 100}",
            "{\"sourceAccountId\": \"abc\", \"destinationAccountNumber\": \"%2$s\", \"amountCents\": 100}",
            "{\"sourceAccountId\": \"%1$s\", \"amountCents\": 100}",
            "{\"sourceAccountId\": \"%1$s\", \"destinationAccountNumber\": \"%2$s\"}",
            "{\"sourceAccountId\": \"%1$s\", \"destinationAccountNumber\": \"%2$s\", \"amountCents\": 100, \"createdBy\": \"bob\"}",
            "{\"sourceAccountId\": \"%1$s\", \"destinationAccountNumber\": \"%2$s\", \"amountCents\": 100, \"description\": \"\\u0000\"}"
    })
    void missingOrBadFieldIsRefused(String json) {
        expectNothingMoved(post("transfers", null, json.formatted(idOf(mine), bobs)), 400, "VALIDATION_FAILED");
    }

    @Test
    void descriptionOver140CharactersIsRefused() {
        String json = body(idOf(mine), bobs, "100").replace("rent", "x".repeat(141));
        expectNothingMoved(post("transfers", null, json), 400, "VALIDATION_FAILED");
    }

    @Test
    void senderCanViewTheTransfer() {
        String location = transfer(mine, bobs, 4000).expectStatus().isCreated()
                .returnResult(String.class).getResponseHeaders().getFirst("Location");

        client.get().uri(location).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(6)
                .jsonPath("$.type").isEqualTo("TRANSFER")
                .jsonPath("$.amountCents").isEqualTo(4000)
                .jsonPath("$.description").isEqualTo("rent");
    }

    @Test
    void receiverCanViewTheTransfer() {
        deposit(bobs, 500);
        UUID id = service.transfer("bob", UUID.fromString(idOf(bobs)), mine, new Money(500), "gift").id();
        view(id, null).expectStatus().isOk().expectBody().jsonPath("$.amountCents").isEqualTo(500);
    }

    @Test
    void strangersMissingTransfersAndDepositsAreNotFound() {
        deposit(bobs, 500);
        String carols = saveAccountOwnedBy("carol");
        UUID others = service.transfer("bob", UUID.fromString(idOf(bobs)), carols, new Money(500), null).id();
        UUID myDeposit = service.deposit("local-test-teller", mine, new Money(1), null).id();

        String stranger = refusal(view(others, null), 404);
        assertThat(stranger).contains("TRANSFER_NOT_FOUND");
        assertThat(refusal(view(UUID.randomUUID(), null), 404)).isEqualTo(stranger);
        assertThat(refusal(view(myDeposit, null), 404)).isEqualTo(stranger);
    }

    @Test
    void tellerMayNotViewTransfers() {
        expectRefused(view(UUID.randomUUID(), "teller"), 403, "FORBIDDEN");
    }

    private RestTestClient.ResponseSpec transfer(String from, String to, long cents) {
        return post("transfers", null, body(idOf(from), to, Long.toString(cents)));
    }

    private RestTestClient.ResponseSpec view(UUID id, String testUser) {
        var request = client.get().uri("/api/v1/transfers/" + id);
        if (testUser != null) {
            request.header("X-Test-User", testUser);
        }
        return request.exchange();
    }

    private static String body(String sourceId, String destination, String amount) {
        return """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": %s, "description": "rent"}
                """.formatted(sourceId, destination, amount);
    }

    private void deposit(String number, long cents) {
        service.deposit("local-test-teller", number, new Money(cents), null);
    }

    private void expectNothingMoved(RestTestClient.ResponseSpec response, int status, String code) {
        expectRefused(response, status, code);
        assertNothingMoved();
    }

    private void assertNothingMoved() {
        assertThat(balance(mine)).isEqualTo(10_000);
        assertThat(countLines(mine)).isEqualTo(1);
        assertThat(countLines(bobs)).isZero();
    }

    /** The whole error, without the correlation ID and address, which always differ. */
    private static String refusal(RestTestClient.ResponseSpec response, int status) {
        String body = response.expectStatus().isEqualTo(status)
                .expectBody(String.class).returnResult().getResponseBody();
        return body.replaceAll("\"(correlationId|instance)\":\"[^\"]*\"", "");
    }

    private String idOf(String number) {
        return jdbc.sql("SELECT id::text FROM accounts WHERE account_number = ?").param(number)
                .query(String.class).single();
    }
}
