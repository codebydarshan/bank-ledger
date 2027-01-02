package com.bankledger.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankledger.DatabaseTest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.web.servlet.client.RestTestClient;

class SiteTest extends DatabaseTest {

    @Value("${local.server.port}")
    private int port;

    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/app/main.js", "/app/login.js", "/app/api.js", "/app/style.css", "/app/icon.svg",
            "/app/settings.json"})
    void siteOpensWithoutALoginAndRunsOnlyItsOwnCode(String path) {
        client.get().uri(path).exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Content-Security-Policy", "default-src 'self'; "
                        + "connect-src 'self' http://localhost:8081; object-src 'none'; base-uri 'none'; "
                        + "form-action 'none'; frame-ancestors 'none'");
    }

    /** The browser would refuse such code because of the rule above, and the page would be broken. */
    @Test
    void pageHasNoCodeOrStyleInsideTheHtml() {
        String page = client.get().uri("/").exchange().expectBody(String.class).returnResult().getResponseBody();
        assertThat(page).contains("/app/main.js").doesNotContainPattern("<script(?![^>]*src=)|<style|style=|\\son\\w+=");
    }

    @Test
    void siteLearnsWhereToLogIn() {
        client.get().uri("/app/settings.json").exchange().expectBody()
                .jsonPath("$.issuer").isEqualTo("http://localhost:8081/realms/bankledger")
                .jsonPath("$.clientId").isEqualTo("bankledger-site");
    }

    /** Swagger UI needs code inside its HTML, so it must not get the site's rule. */
    @Test
    void swaggerKeepsWorking() {
        client.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk()
                .expectHeader().doesNotExist("Content-Security-Policy");
    }
}
