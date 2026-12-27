package com.bankledger.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.util.UUID;

import com.bankledger.DatabaseTest;
import com.bankledger.audit.AuditLog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

class AccountServiceTest extends DatabaseTest {

    @Autowired
    private AccountRepository accounts;
    @Autowired
    private AccountNumberGenerator realNumbers;
    @Autowired
    private Clock clock;
    @Autowired
    private AuditLog audit;
    @Autowired
    private TransactionTemplate transaction;
    @Value("${local.server.port}")
    private int port;

    @Test
    void picksAnotherNumberWhenOneIsTaken() {
        String taken = realNumbers.generate();
        String free = realNumbers.generate();
        serviceWithNumbers(taken).open("alice", AccountType.CHEQUING);

        Account second = serviceWithNumbers(taken, taken, free).open("bob", AccountType.SAVINGS);

        assertThat(second.accountNumber()).isEqualTo(free);
    }

    @Test
    void givesUpAfterFiveAttempts() {
        String taken = realNumbers.generate();
        String free = realNumbers.generate();
        serviceWithNumbers(taken).open("alice", AccountType.CHEQUING);

        assertThatThrownBy(() -> serviceWithNumbers(taken, taken, taken, taken, taken, free)
                .open("bob", AccountType.SAVINGS))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutLocalProfileEveryRequestIsRefused() {
        var client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();

        expectRefused(client.post().uri("/api/v1/accounts")
                .contentType(MediaType.APPLICATION_JSON).body("{\"type\": \"CHEQUING\"}").exchange());
        expectRefused(client.get().uri("/api/v1/accounts").exchange());
        expectRefused(client.post().uri("/api/v1/deposits").header("X-Test-User", "teller")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"accountNumber\": \"400000000001\", \"amountCents\": 100}").exchange());
        expectRefused(client.get().uri("/api/v1/accounts/" + UUID.randomUUID()).exchange());
    }

    private static void expectRefused(RestTestClient.ResponseSpec response) {
        response.expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED");
    }

    /** A service whose generator returns exactly these numbers, in order. */
    private AccountService serviceWithNumbers(String... numbers) {
        return new AccountService(accounts, new AccountNumberGenerator() {
            private int next = 0;

            @Override
            String generate() {
                return numbers[next++];
            }
        }, clock, audit, transaction);
    }
}
