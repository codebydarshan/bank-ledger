package com.bankledger.platform;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Describes the API for Swagger UI, including where its login button sends the user. */
@Configuration
class ApiDocsConfiguration {

    private static final String LOGIN = "Keycloak";

    @Bean
    OpenAPI apiDocs(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer) {
        // Keycloak's own page asks for the password. This page gets only a code, and swaps it for a token.
        var login = new OAuthFlow()
                .authorizationUrl(issuer + "/protocol/openid-connect/auth")
                .tokenUrl(issuer + "/protocol/openid-connect/token")
                .scopes(new Scopes());
        return new OpenAPI()
                .info(new Info().title("Bank ledger").version("v1").description("""
                        Amounts are whole cents. Click "Authorize" to log in; a login lasts 5 minutes. \
                        Each user may send 120 reads and 30 other requests a minute."""))
                .components(new Components().addSecuritySchemes(LOGIN, new SecurityScheme()
                        .type(SecurityScheme.Type.OAUTH2)
                        .flows(new OAuthFlows().authorizationCode(login))))
                .addSecurityItem(new SecurityRequirement().addList(LOGIN));
    }
}
