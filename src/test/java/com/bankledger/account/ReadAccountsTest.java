package com.bankledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.bankledger.DatabaseTest;
import com.bankledger.TestLogin;
import com.bankledger.account.AccountController.AccountResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Every request here comes from local-test-user. */
class ReadAccountsTest extends DatabaseTest {

    private static final String ME = "local-test-user";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private AccountService service;

    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .defaultHeader("Authorization", TestLogin.as(null)).build();
    }

    @Test
    void newAccountCanBeReadAtTheAddressInTheReply() {
        var created = client.post().uri("/api/v1/accounts")
                .contentType(MediaType.APPLICATION_JSON).body("{\"type\": \"SAVINGS\"}").exchange()
                .expectStatus().isCreated()
                .returnResult(AccountResponse.class);

        client.get().uri(created.getResponseHeaders().getFirst(HttpHeaders.LOCATION)).exchange()
                .expectStatus().isOk()
                .expectBody(AccountResponse.class).isEqualTo(created.getResponseBody());
    }

    @Test
    void listShowsMyAccountsOldestFirstAndNobodyElses() {
        UUID first = service.open(ME, AccountType.CHEQUING).id();
        UUID notMine = service.open("someone-else", AccountType.CHEQUING).id();
        UUID second = service.open(ME, AccountType.SAVINGS).id();

        List<UUID> listed = client.get().uri("/api/v1/accounts").exchange()
                .expectStatus().isOk()
                .returnResult(new ParameterizedTypeReference<List<AccountResponse>>() { })
                .getResponseBody().stream().map(AccountResponse::id).toList();

        assertThat(listed).containsSubsequence(first, second).doesNotContain(notMine);
    }

    @Test
    void someoneElsesAccountLooksLikeAMissingOne() {
        expectNotFound(service.open("someone-else", AccountType.CHEQUING).id().toString());
        expectNotFound(UUID.randomUUID().toString());
    }

    @Test
    void settlementAccountCannotBeRead() {
        expectNotFound("00000000-0000-0000-0000-000000000001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "not-an-id"})
    void malformedIdIsRefused(String id) {
        client.get().uri("/api/v1/accounts/" + id).exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.code").isEqualTo("VALIDATION_FAILED");
    }

    private void expectNotFound(String id) {
        client.get().uri("/api/v1/accounts/" + id).exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.code").isEqualTo("ACCOUNT_NOT_FOUND")
                .jsonPath("$.detail").isEqualTo("You have no account with this ID.");
    }
}
