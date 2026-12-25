package com.bankledger.platform;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Stands in for real login until step 6. */
@Configuration
class TemporaryUserConfiguration {

    /** Only with the "local" profile: everyone is the same test user. */
    @Bean
    @Profile("local")
    CurrentUser localTestUser() {
        return () -> "local-test-user";
    }

    /** Everywhere else: refuse, so a forgotten setting never leaves the service open. */
    @Bean
    @Profile("!local")
    CurrentUser nobody() {
        return () -> {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "Log in to use this address.");
        };
    }
}
