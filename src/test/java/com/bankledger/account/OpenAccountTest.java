package com.bankledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankledger.DatabaseTest;
import com.bankledger.TestLogin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

class OpenAccountTest extends DatabaseTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcClient jdbc;

    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .defaultHeader("Authorization", TestLogin.as(null)).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHEQUING", "SAVINGS"})
    void opensAnEmptyAccountForTheCaller(String type) {
        post("{\"type\": \"" + type + "\"}")
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(7)
                .jsonPath("$.id").exists()
                .jsonPath("$.type").isEqualTo(type)
                .jsonPath("$.currency").isEqualTo("CAD")
                .jsonPath("$.status").isEqualTo("ACTIVE")
                .jsonPath("$.balanceCents").isEqualTo(0)
                .jsonPath("$.createdAt").exists()
                .jsonPath("$.accountNumber").value(String.class, number ->
                        assertThat(jdbc.sql("SELECT owner_subject FROM accounts WHERE account_number = ?")
                                .param(number).query(String.class).single()).isEqualTo("local-test-user"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"type\": null}",
            "{\"type\": \"\"}",
            "{\"type\": \"chequing\"}",
            "{\"type\": \"CREDIT\"}",
            "{\"type\": 0}",
            "{\"type\": \"CHEQUING\", \"balanceCents\": 1000000}",
            "{\"type\": \"CHEQUING\", \"ownerSubject\": \"someone-else\"}",
            "null",
            "not json",
            ""
    })
    void badRequestIsRefusedAndNothingIsSaved(String body) {
        long before = countAccounts();

        post(body)
                .expectStatus().isBadRequest()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.type").isEqualTo("urn:bankledger:problem:validation-failed")
                .jsonPath("$.title").exists()
                .jsonPath("$.status").isEqualTo(400)
                .jsonPath("$.detail").exists()
                .jsonPath("$.code").isEqualTo("VALIDATION_FAILED")
                .jsonPath("$.correlationId").exists();

        assertThat(countAccounts()).isEqualTo(before);
    }

    @Test
    void unknownAddressUsesTheSameErrorFormat() {
        client.get().uri("/api/v1/nothing-here").exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("NOT_FOUND")
                .jsonPath("$.correlationId").exists();
    }

    private RestTestClient.ResponseSpec post(String body) {
        return client.post().uri("/api/v1/accounts")
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
    }

    private long countAccounts() {
        return jdbc.sql("SELECT count(*) FROM accounts").query(Long.class).single();
    }
}
