package com.bankledger.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.bankledger.DatabaseTest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ApiDocsTest extends DatabaseTest {

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/swagger-ui/index.html", "/swagger-ui/oauth2-redirect.html", "/v3/api-docs",
            "/v3/api-docs/swagger-config"})
    void pageOpensWithoutALogin(String path) {
        client.get().uri(path).exchange().expectStatus().isOk();
    }

    @Test
    void describesExactlyTheRealEndpoints() {
        var real = requestMappingHandlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream()
                        .filter(path -> path.startsWith("/api/"))
                        .flatMap(path -> mapping.getMethodsCondition().getMethods().stream()
                                .map(method -> method.name().toLowerCase() + " " + path)))
                .collect(Collectors.toSet());
        var described = docs().get("paths").properties().stream()
                .flatMap(path -> path.getValue().propertyNames().stream().map(method -> method + " " + path.getKey()))
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(described).hasSizeGreaterThanOrEqualTo(11).containsExactlyInAnyOrderElementsOf(real);
    }

    @Test
    void everyPaymentAsksForAKeyAndEveryEndpointIsExplained() {
        for (Map.Entry<String, JsonNode> path : docs().get("paths").properties()) {
            for (Map.Entry<String, JsonNode> method : path.getValue().properties()) {
                JsonNode operation = method.getValue();
                assertThat(operation.path("summary").asString("")).as(path.getKey()).contains("Role: ");
                boolean payment = path.getKey().matches("/api/v1/(deposits|withdrawals|transfers)");
                assertThat(operation.path("parameters").toString().contains("Idempotency-Key"))
                        .as(path.getKey()).isEqualTo(payment);
                boolean creates = payment || path.getKey().equals("/api/v1/accounts") && method.getKey().equals("post");
                assertThat(operation.path("responses").propertyNames()).as(path.getKey())
                        .containsExactly(creates ? "201" : "200");
            }
        }
    }

    @Test
    void loginGoesToKeycloakAndNeverAsksForThePasswordHere() {
        JsonNode flows = docs().at("/components/securitySchemes/Keycloak/flows");
        assertThat(flows.propertyNames()).containsExactly("authorizationCode");
        assertThat(flows.at("/authorizationCode/authorizationUrl").asString())
                .isEqualTo("http://localhost:8081/realms/bankledger/protocol/openid-connect/auth");
    }

    private JsonNode docs() {
        return JsonMapper.shared().readTree(client.get().uri("/v3/api-docs").exchange()
                .expectStatus().isOk().expectBody(String.class).returnResult().getResponseBody());
    }
}
