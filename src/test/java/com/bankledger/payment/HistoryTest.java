package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.bankledger.payment.HistoryController.EntryResponse;
import com.bankledger.posting.Money;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.web.servlet.client.RestTestClient;

class HistoryTest extends PaymentTest {

    private static final String ME = "local-test-user";

    private String mine;
    private String bobs;

    @BeforeEach
    void openAccounts() {
        mine = saveAccountOwnedBy(ME);
        bobs = saveAccountOwnedBy("bob");
    }

    @Test
    void newAccountHasAnEmptyHistory() {
        assertThat(history("")).isEmpty();
    }

    @Test
    void showsEachKindOfMovementNewestFirst() {
        deposit(mine, 10_000);
        service.withdraw("local-test-teller", mine, new Money(1000), "cash");
        UUID sent = service.transfer(ME, UUID.fromString(idOf(mine)), bobs, new Money(4000), "rent").id();
        service.transfer("bob", UUID.fromString(idOf(bobs)), mine, new Money(500), "refund");

        assertThat(history("")).extracting(e -> e.movementType() + " " + e.direction() + " "
                + e.amountCents() + " " + e.balanceAfterCents() + " " + e.description())
                .containsExactly(
                        "TRANSFER CREDIT 500 5500 refund",
                        "TRANSFER DEBIT 4000 5000 rent",
                        "WITHDRAWAL DEBIT 1000 9000 cash",
                        "DEPOSIT CREDIT 10000 10000 null");
        assertThat(history("").get(1).movementId()).isEqualTo(sent);
    }

    @Test
    void showsOnlyTheDocumentedFields() {
        deposit(mine, 100);
        get(idOf(mine), "", null).expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].length()").isEqualTo(8)
                .jsonPath("$[0].id").exists()
                .jsonPath("$[0].movementId").exists()
                .jsonPath("$[0].movementType").isEqualTo("DEPOSIT")
                .jsonPath("$[0].direction").isEqualTo("CREDIT")
                .jsonPath("$[0].amountCents").isEqualTo(100)
                .jsonPath("$[0].balanceAfterCents").isEqualTo(100)
                .jsonPath("$[0].createdAt").exists();
    }

    @Test
    void olderLinesHaveNoRepeatsOrGapsWhenNewMoneyArrives() {
        for (int cents = 1; cents <= 5; cents++) {
            deposit(mine, cents);
        }
        List<EntryResponse> first = history("?limit=2");
        deposit(mine, 6);
        List<EntryResponse> second = history("?limit=2&before=" + first.getLast().id());
        List<EntryResponse> third = history("?limit=2&before=" + second.getLast().id());

        assertThat(first).extracting(EntryResponse::amountCents).containsExactly(5L, 4L);
        assertThat(second).extracting(EntryResponse::amountCents).containsExactly(3L, 2L);
        assertThat(third).extracting(EntryResponse::amountCents).containsExactly(1L);
        assertThat(history("?before=" + third.getLast().id())).isEmpty();
    }

    @Test
    void limitIs20ByDefaultAndAtMost100() {
        for (int i = 0; i < 101; i++) {
            deposit(mine, 1);
        }
        assertThat(history("")).hasSize(20);
        assertThat(history("?limit=1")).hasSize(1);
        assertThat(history("?limit=100")).hasSize(100);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "?limit=0", "?limit=-1", "?limit=101", "?limit=abc", "?limit=2.5",
            "?before=0", "?before=-1", "?before=abc", "?before=99999999999999999999"
    })
    void badLimitOrBeforeIsRefused(String query) {
        expectRefused(get(idOf(mine), query, null), 400, "VALIDATION_FAILED");
    }

    @Test
    void malformedAccountIdIsRefused() {
        expectRefused(get("abc", "", null), 400, "VALIDATION_FAILED");
    }

    @Test
    void someoneElsesAndSettlementHistoryLookLikeAMissingAccount() {
        deposit(bobs, 100);
        String missing = refusal(get(UUID.randomUUID().toString(), "", null), 404);
        assertThat(missing).contains("ACCOUNT_NOT_FOUND");
        assertThat(refusal(get(idOf(bobs), "", null), 404)).isEqualTo(missing);
        assertThat(refusal(get("00000000-0000-0000-0000-000000000001", "", null), 404)).isEqualTo(missing);
    }

    @Test
    void frozenAccountCanStillBeRead() {
        deposit(mine, 100);
        freeze(mine);
        assertThat(history("")).hasSize(1);
    }

    @Test
    void tellerAndUnknownUserAreRefused() {
        expectRefused(get(idOf(mine), "", "teller"), 403, "FORBIDDEN");
        expectRefused(get(idOf(mine), "", "stranger"), 401, "UNAUTHENTICATED");
    }

    private List<EntryResponse> history(String query) {
        return get(idOf(mine), query, null).expectStatus().isOk()
                .returnResult(new ParameterizedTypeReference<List<EntryResponse>>() { })
                .getResponseBody();
    }

    private RestTestClient.ResponseSpec get(String accountId, String query, String testUser) {
        var request = client.get().uri("/api/v1/accounts/" + accountId + "/entries" + query);
        if (testUser != null) {
            request.header("X-Test-User", testUser);
        }
        return request.exchange();
    }
}
