package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.client.RestTestClient;

class CashTest extends PaymentTest {

    private String account;

    @BeforeEach
    void openAccount() {
        account = saveAccountOwnedBy("alice");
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

        assertThat(balance(account)).isEqualTo(5000);
        assertThat(linesOfLatestEntry(account)).isEqualTo("SYSTEM DEBIT 5000 -, CUSTOMER CREDIT 5000 5000");
    }

    @Test
    void withdrawalTakesMoneyAndWritesBothLines() {
        asTeller("deposits", account, 5000).expectStatus().isCreated();

        asTeller("withdrawals", account, 2000)
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.type").isEqualTo("WITHDRAWAL");

        assertThat(balance(account)).isEqualTo(3000);
        assertThat(linesOfLatestEntry(account)).isEqualTo("CUSTOMER DEBIT 2000 3000, SYSTEM CREDIT 2000 -");
    }

    @Test
    void wholeBalanceCanBeWithdrawnButNotOneCentMore() {
        asTeller("deposits", account, 5000).expectStatus().isCreated();

        expectRefused(asTeller("withdrawals", account, 5001), 422, "INSUFFICIENT_FUNDS");
        assertThat(balance(account)).isEqualTo(5000);
        assertThat(countLines(account)).isEqualTo(1);

        asTeller("withdrawals", account, 5000).expectStatus().isCreated();
        assertThat(balance(account)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void customerMayNotMoveCash(String path) {
        expectRefused(post(path, null, body(account, 100)), 403, "FORBIDDEN");
        assertThat(countLines(account)).isZero();
    }

    @Test
    void tellerMayNotOpenCustomerAccounts() {
        expectRefused(post("accounts", "teller", "{\"type\": \"CHEQUING\"}"), 403, "FORBIDDEN");
    }

    @Test
    void unknownTestUserIsRefused() {
        expectRefused(post("deposits", "stranger", body(account, 100)), 401, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void tellerMayNotServeTheirOwnAccount(String path) {
        expectRefused(asTeller(path, saveAccountOwnedBy("local-test-teller"), 100), 403, "SELF_DEALING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposits", "withdrawals"})
    void frozenAccountIsRefused(String path) {
        freeze(account);

        expectRefused(asTeller(path, account, 100), 422, "ACCOUNT_FROZEN");
        assertThat(countLines(account)).isZero();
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
        assertThat(countLines(account)).isZero();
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
        assertThat(balance(account)).isEqualTo(100_000_001);
    }

    private RestTestClient.ResponseSpec asTeller(String path, String number, long cents) {
        return post(path, "teller", body(number, cents));
    }

    private static String body(String number, long cents) {
        return body(number, cents, "test");
    }

    private static String body(String number, long cents, String description) {
        return "{\"accountNumber\": \"%s\", \"amountCents\": %d, \"description\": \"%s\"}"
                .formatted(number, cents, description);
    }
}
