package com.bankledger.platform;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells the website where to log in. The address differs between this computer and a server. */
@Hidden
@RestController
class SiteSettings {

    record Settings(String issuer, String clientId) {
    }

    private final Settings settings;

    SiteSettings(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer) {
        this.settings = new Settings(issuer, "bankledger-site");
    }

    @GetMapping("/app/settings.json")
    Settings settings() {
        return settings;
    }
}
