package com.bankledger.platform;

import com.bankledger.DatabaseTest;
import com.bankledger.TestLogin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

/** The address of the public keys is one where nobody answers. */
@TestPropertySource(properties = "test.jwk-set-uri=http://127.0.0.1:1/keys")
class LoginSystemDownTest extends DatabaseTest {

    @Value("${local.server.port}")
    private int port;

    @Test
    void tokenThatCannotBeCheckedIsNotTrusted() {
        var client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();

        client.get().uri("/api/v1/accounts").header("Authorization", TestLogin.as(null)).exchange()
                .expectStatus().isEqualTo(500)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("INTERNAL_SERVER_ERROR")
                .jsonPath("$.correlationId").exists();
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }
}
