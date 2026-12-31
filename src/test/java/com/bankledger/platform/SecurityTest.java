package com.bankledger.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.bankledger.DatabaseTest;
import com.bankledger.TestLogin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class SecurityTest extends DatabaseTest {

    private record Endpoint(HttpMethod method, String path) {
    }

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    /** Finds the endpoints by itself, so a new one cannot be forgotten. */
    @Test
    void everyEndpointNeedsATokenAndARole() {
        List<Endpoint> endpoints = endpoints();
        assertThat(endpoints).hasSizeGreaterThanOrEqualTo(11);
        for (Endpoint endpoint : endpoints) {
            expectUnauthenticated(send(endpoint, null));
            expectUnauthenticated(send(endpoint, TestLogin.as("stranger")));
            expectForbidden(send(endpoint, TestLogin.bearer("nobody-special")));
            expectForbidden(send(endpoint, TestLogin.bearer("nobody-special", "customer", "SUPERUSER")));
        }
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/v1/accounts,             CUSTOMER",
            "GET,  /api/v1/accounts,             CUSTOMER",
            "GET,  /api/v1/accounts/{id},        CUSTOMER ADMIN",
            "POST, /api/v1/accounts/{id}/freeze, ADMIN",
            "POST, /api/v1/accounts/{id}/unfreeze, ADMIN",
            "GET,  /api/v1/accounts/{id}/entries, CUSTOMER ADMIN",
            "POST, /api/v1/transfers,            CUSTOMER",
            "GET,  /api/v1/transfers/{id},       CUSTOMER ADMIN",
            "POST, /api/v1/deposits,             TELLER",
            "POST, /api/v1/withdrawals,          TELLER",
            "GET,  /api/v1/admin/reconciliation, ADMIN"
    })
    void onlyTheRightRoleGetsPastTheRoleCheck(String method, String path, String allowed) {
        var endpoint = new Endpoint(HttpMethod.valueOf(method), path);
        for (String role : List.of("CUSTOMER", "TELLER", "ADMIN")) {
            int status = send(endpoint, TestLogin.bearer("role-test", role))
                    .returnResult(String.class).getStatus().value();
            if (List.of(allowed.split(" ")).contains(role)) {
                assertThat(status).as(role).isNotIn(401, 403, 500);
            } else {
                assertThat(status).as(role).isEqualTo(403);
            }
        }
    }

    @Test
    void validTokenIsAccepted() {
        accounts(TestLogin.as(null)).expectStatus().isOk();
    }

    @Test
    void changedRoleBreaksTheSignature() {
        String[] parts = TestLogin.as(null).split("\\.");
        String claims = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertThat(claims).contains("CUSTOMER");
        parts[1] = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(claims.replace("CUSTOMER", "TELLER").getBytes(StandardCharsets.UTF_8));
        expectUnauthenticated(accounts(String.join(".", parts)));
    }

    @Test
    void unsignedTokenIsRefused() {
        String claims = TestLogin.as(null).split("\\.")[1];
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        expectUnauthenticated(accounts("Bearer " + header + "." + claims + "."));
    }

    @Test
    void expiredTokenIsRefused() {
        Instant now = Instant.now();
        expectUnauthenticated(accounts(TestLogin.bearer(claims -> claims
                .issueTime(Date.from(now.minusSeconds(420)))
                .expirationTime(Date.from(now.minusSeconds(120))), "alice", "CUSTOMER")));
    }

    @Test
    void tokenFromAnotherIssuerIsRefused() {
        expectUnauthenticated(accounts(TestLogin.bearer(
                claims -> claims.issuer("http://localhost:8081/realms/other"), "alice", "CUSTOMER")));
    }

    @Test
    void tokenForAnotherProgramIsRefused() {
        expectUnauthenticated(accounts(TestLogin.bearer(
                claims -> claims.audience("another-api"), "alice", "CUSTOMER")));
        expectUnauthenticated(accounts(TestLogin.bearer(
                claims -> claims.audience((String) null), "alice", "CUSTOMER")));
    }

    @Test
    void tokenWithoutAUserIsRefused() {
        expectUnauthenticated(accounts(TestLogin.bearer(claims -> { }, null, "CUSTOMER")));
    }

    @Test
    void strangeRoleFormatGivesNoRole() {
        for (Object access : new Object[] {"CUSTOMER", List.of("CUSTOMER"), Map.of("roles", "CUSTOMER")}) {
            expectForbidden(accounts(TestLogin.bearer(claims -> claims.claim("realm_access", access), "alice")));
        }
    }

    @ParameterizedTest
    @CsvSource({"Bearer", "Bearer abc", "Basic YWxpY2U6cGFzc3dvcmQ=", "abc"})
    void otherAuthorizationHeadersAreRefused(String header) {
        expectUnauthenticated(accounts(header));
    }

    @Test
    void oldTestUserHeaderNoLongerWorks() {
        expectUnauthenticated(client.get().uri("/api/v1/admin/reconciliation").header("X-Test-User", "admin")
                .exchange());
    }

    @Test
    void onlyTheHealthCheckAndSwaggerArePublic() {
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
        client.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk();
        expectUnauthenticated(client.get().uri("/actuator").exchange());
        expectUnauthenticated(client.get().uri("/nothing-here").exchange());
    }

    private RestTestClient.ResponseSpec accounts(String authorization) {
        return send(new Endpoint(HttpMethod.GET, "/api/v1/accounts"), authorization);
    }

    private RestTestClient.ResponseSpec send(Endpoint endpoint, String authorization) {
        var request = client.method(endpoint.method()).uri(endpoint.path().replace("{id}", UUID.randomUUID().toString()));
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        if (endpoint.method() == HttpMethod.POST) {
            request.contentType(MediaType.APPLICATION_JSON).body("{}");
        }
        return request.exchange();
    }

    private List<Endpoint> endpoints() {
        return requestMappingHandlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream()
                        .filter(path -> path.startsWith("/api/"))
                        .flatMap(path -> mapping.getMethodsCondition().getMethods().stream()
                                .map(method -> new Endpoint(method.asHttpMethod(), path))))
                .toList();
    }

    private static void expectUnauthenticated(RestTestClient.ResponseSpec response) {
        response.expectStatus().isUnauthorized()
                .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("UNAUTHENTICATED")
                .jsonPath("$.correlationId").exists();
    }

    private static void expectForbidden(RestTestClient.ResponseSpec response) {
        response.expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("FORBIDDEN");
    }
}
