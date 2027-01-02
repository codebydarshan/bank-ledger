package com.bankledger.platform;

import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import jakarta.servlet.DispatcherType;

import io.github.bucket4j.TimeMeter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Every request needs a valid token, except the health check and the web pages. Spring checks the token's
 * signature, issuer, audience and end time, using the settings in application.yaml.
 */
@Configuration
class SecurityConfiguration {

    @Bean
    SecurityFilterChain security(HttpSecurity http, HandlerExceptionResolver handlerExceptionResolver,
            @Value("${bankledger.rate-limit.reads-per-minute}") int readsPerMinute,
            @Value("${bankledger.rate-limit.changes-per-minute}") int changesPerMinute,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") URI issuer) {
        // Uses the same error format as everything else.
        AuthenticationEntryPoint refuse = (request, response, error) ->
                handlerExceptionResolver.resolveException(request, response, null,
                        // This one means Keycloak cannot be reached, so the caller did nothing wrong.
                        error instanceof AuthenticationServiceException ? error
                                : new ApiException(ErrorCode.UNAUTHENTICATED, "Send a valid login token."));
        return http
                .authorizeHttpRequests(requests -> requests
                        // Lets an error page through; the request behind it was already checked.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        // The pages must open before anyone can log in on them. Their requests need a token.
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/app/**",
                                "/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs/swagger-config").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(refuse)
                        .withObjectPostProcessor(sendAllFailuresTo(refuse))
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(tokenConverter())))
                .addFilterAfter(new RateLimitFilter(
                        new RateLimiter(readsPerMinute, TimeMeter.SYSTEM_NANOTIME),
                        new RateLimiter(changesPerMinute, TimeMeter.SYSTEM_NANOTIME),
                        handlerExceptionResolver), AuthorizationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(refuse))
                .headers(headers -> headers.addHeaderWriter(siteRules(issuer)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // This protects logins kept in cookies. We use none, so there is nothing to protect.
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    /** Lets the website run only its own code, and talk only to this service and Keycloak. */
    private static HeaderWriter siteRules(URI issuer) {
        String keycloak = issuer.getScheme() + "://" + issuer.getAuthority();
        return new DelegatingRequestMatcherHeaderWriter(
                request -> request.getRequestURI().equals("/") || request.getRequestURI().equals("/index.html")
                        || request.getRequestURI().startsWith("/app/"),
                new StaticHeadersWriter("Content-Security-Policy", "default-src 'self'; connect-src 'self' " + keycloak
                        + "; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"));
    }

    /** Without this, Spring answers in its own format when the token cannot be checked. */
    private static ObjectPostProcessor<BearerTokenAuthenticationFilter> sendAllFailuresTo(
            AuthenticationEntryPoint refuse) {
        return new ObjectPostProcessor<>() {
            @Override
            public <F extends BearerTokenAuthenticationFilter> F postProcess(F filter) {
                filter.setAuthenticationFailureHandler(refuse::commence);
                return filter;
            }
        };
    }

    private static JwtAuthenticationConverter tokenConverter() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(SecurityConfiguration::roles);
        return converter;
    }

    /** The only place that turns Keycloak's role names into ours. Unknown roles are ignored. */
    private static Collection<GrantedAuthority> roles(Jwt token) {
        Object access = token.getClaim("realm_access");
        Object names = access instanceof Map<?, ?> map ? map.get("roles") : null;
        if (!(names instanceof Collection<?> given)) {
            return List.of();
        }
        return Stream.of(Role.values()).filter(role -> given.contains(role.name()))
                .<GrantedAuthority>map(role -> new SimpleGrantedAuthority(role.name())).toList();
    }
}
