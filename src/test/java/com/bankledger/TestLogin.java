package com.bankledger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/**
 * Plays the part of Keycloak: signs tokens with its own key and publishes the public half. The
 * service checks these tokens with the same code and settings as real ones.
 */
public final class TestLogin {

    public static final String CUSTOMER = "local-test-user";
    public static final String TELLER = "local-test-teller";

    private static final String ISSUER = "http://localhost:8081/realms/bankledger";
    private static final RSAKey KEY = newKey();
    private static final RSAKey WRONG_KEY = newKey();

    private TestLogin() {
    }

    /** The Authorization header for "teller", "admin", "stranger" (a forged token) or, for null, a customer. */
    public static String as(String testUser) {
        return switch (testUser) {
            case null -> bearer(CUSTOMER, "CUSTOMER");
            case "teller" -> bearer(TELLER, "TELLER");
            case "admin" -> bearer("local-test-admin", "ADMIN");
            case "stranger" -> "Bearer " + sign(WRONG_KEY, claims(CUSTOMER, "CUSTOMER").build());
            default -> throw new IllegalArgumentException(testUser);
        };
    }

    public static String bearer(String subject, String... roles) {
        return bearer(claims -> { }, subject, roles);
    }

    /** A correctly signed token with some details changed. */
    public static String bearer(Consumer<JWTClaimsSet.Builder> changes, String subject, String... roles) {
        var claims = claims(subject, roles);
        changes.accept(claims);
        return "Bearer " + sign(KEY, claims.build());
    }

    /** Starts a small web server with the public key, and returns its address. */
    static String publishKey() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            byte[] keys = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/keys", exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, keys.length);
                exchange.getResponseBody().write(keys);
                exchange.close();
            });
            server.start();
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/keys";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JWTClaimsSet.Builder claims(String subject, String... roles) {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(ISSUER)
                .audience("bank-ledger-api")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("realm_access", Map.of("roles", List.of(roles)));
    }

    private static String sign(RSAKey key, JWTClaimsSet claims) {
        try {
            var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
            token.sign(new RSASSASigner(key));
            return token.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
