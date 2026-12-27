package com.bankledger.platform;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Stands in for real login until step 6. */
@Configuration
class TemporaryUserConfiguration {

    /**
     * Only with the "local" profile: a test customer, or a test teller or admin when the
     * request has the header "X-Test-User: teller" or "X-Test-User: admin".
     */
    @Bean
    @Profile("local")
    CurrentUser localTestUser(HttpServletRequest request) {
        return required -> {
            String header = request.getHeader("X-Test-User");
            Role role;
            String subject;
            if (header == null) {
                role = Role.CUSTOMER;
                subject = "local-test-user";
            } else if (header.equals("teller")) {
                role = Role.TELLER;
                subject = "local-test-teller";
            } else if (header.equals("admin")) {
                role = Role.ADMIN;
                subject = "local-test-admin";
            } else {
                throw new ApiException(ErrorCode.UNAUTHENTICATED, "Unknown X-Test-User.");
            }
            if (role != required) {
                throw new ApiException(ErrorCode.FORBIDDEN, "This needs the role " + required + ".");
            }
            return subject;
        };
    }

    /** Everywhere else: refuse, so a forgotten setting never leaves the service open. */
    @Bean
    @Profile("!local")
    CurrentUser nobody() {
        return required -> {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "Log in to use this address.");
        };
    }
}
