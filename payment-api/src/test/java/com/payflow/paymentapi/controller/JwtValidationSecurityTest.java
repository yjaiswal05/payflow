package com.payflow.paymentapi.controller;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.payflow.paymentapi.config.SecurityConfig;
import com.payflow.paymentapi.service.PaymentService;
import com.payflow.paymentapi.service.RedisRateLimitService;
import org.junit.jupiter.api.Test;

@WebFluxTest(
        value = PaymentController.class,
        properties = "security.jwt.secret=01234567890123456789012345678901"
)
@Import({SecurityConfig.class, JwtValidationSecurityTest.MeterRegistryTestConfig.class})
class JwtValidationSecurityTest {

    private static final String TEST_SECRET = "01234567890123456789012345678901";

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private RedisRateLimitService redisRateLimitService;

    @Test
    void invalidSignatureReturnsUnauthorized() throws Exception {
        String token = signToken(
                "another-secret-at-least-32-bytes!!",
                "payflow-api",
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(900));

        assertUnauthorized(token);
    }

    @Test
    void expiredTokenReturnsUnauthorized() throws Exception {
        Instant now = Instant.now();
        String token = signToken(
                TEST_SECRET,
                "payflow-api",
                now.minusSeconds(1200),
                now.minusSeconds(300));

        assertUnauthorized(token);
    }

    @Test
    void incorrectIssuerReturnsUnauthorized() throws Exception {
        Instant now = Instant.now();
        String token = signToken(
                TEST_SECRET,
                "another-service",
                now,
                now.plusSeconds(900));

        assertUnauthorized(token);
    }

    private void assertUnauthorized(String token) {
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", "jwt-validation-test")
                .header("Content-Type", "application/json")
                .bodyValue("""
                        {
                          "orderId": "ORD-JWT-VALIDATION",
                          "amount": 100.00,
                          "currency": "INR"
                        }
                        """)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    private String signToken(
            String secret,
            String issuer,
            Instant issuedAt,
            Instant expiresAt) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer(issuer)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt))
                .claim("roles", java.util.List.of("USER"))
                .build();

        SignedJWT signedJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).build(),
                claims);
        signedJwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return signedJwt.serialize();
    }

    @TestConfiguration
    static class MeterRegistryTestConfig {
        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }
}
