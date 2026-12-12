package com.payflow.paymentapi.controller;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.payflow.paymentapi.config.SecurityConfig;
import com.payflow.paymentapi.entity.Payment;
import com.payflow.paymentapi.service.PaymentService;
import com.payflow.paymentapi.service.RedisRateLimitResult;
import com.payflow.paymentapi.service.RedisRateLimitService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebFluxTest(
        value = PaymentController.class,
        properties = "security.jwt.secret=01234567890123456789012345678901"
)
@Import({SecurityConfig.class,
        PaymentSecurityTest.MeterRegistryTestConfig.class,
        PaymentSecurityTest.TestActuatorController.class})
class PaymentSecurityTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private RedisRateLimitService redisRateLimitService;

    @Autowired
    private ApplicationContext applicationContext;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToApplicationContext(applicationContext)
                .apply(SecurityMockServerConfigurers.springSecurity())
                .build();
    }

    @Test
    void createPaymentWithoutBearerTokenReturnsUnauthorized() {
        webTestClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", "unauthorized-test-001")
                .header("Content-Type", "application/json")
                .bodyValue("""
                        {
                          "orderId": "ORD-NO-AUTH-001",
                          "amount": 100.00,
                          "currency": "INR"
                        }
                        """)
                .exchange()
                .expectStatus().isUnauthorized();

        Mockito.verifyNoInteractions(redisRateLimitService);
    }

    @Test
    void createPaymentWithAuthenticatedJwtReturnsCreated() {
        UUID authenticatedUserId = UUID.fromString(
                "e7fa418f-0f5f-4ff6-8ad7-eee61c1fb5c2");

        Payment payment = new Payment(
                "ORD-JWT-001",
                authenticatedUserId,
                new BigDecimal("499.99"),
                "INR",
                "jwt-test-001");

        Mockito.when(paymentService.createPayment(
                        "ORD-JWT-001",
                        authenticatedUserId,
                        new BigDecimal("499.99"),
                        "INR",
                        "jwt-test-001"))
                .thenReturn(Mono.just(payment));

        Mockito.when(redisRateLimitService.checkLimit(
                        Mockito.anyString(),
                        Mockito.eq(60L),
                        Mockito.eq(30L)))
                .thenReturn(Mono.just(new RedisRateLimitResult(
                        true,
                        1L,
                        29L,
                        0L)));

        WebTestClient authenticatedClient = WebTestClient
                .bindToApplicationContext(applicationContext)
                .apply(SecurityMockServerConfigurers.springSecurity())
                .apply(SecurityMockServerConfigurers.mockJwt()
                        .jwt(jwt -> jwt
                                .subject(authenticatedUserId.toString())
                                .issuer("payflow-api")
                                .issuedAt(Instant.now())
                                .expiresAt(Instant.now().plusSeconds(900)))
                        .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")))
                .configureClient()
                .build();

        authenticatedClient.post()
                .uri("/api/v1/payments")
                .header("Idempotency-Key", "jwt-test-001")
                .header("Content-Type", "application/json")
                .bodyValue("""
                        {
                          "orderId": "ORD-JWT-001",
                          "amount": 499.99,
                          "currency": "INR"
                        }
                        """)
                .exchange()
                .expectStatus().isCreated();

        Mockito.verify(paymentService).createPayment(
                "ORD-JWT-001",
                authenticatedUserId,
                new BigDecimal("499.99"),
                "INR",
                "jwt-test-001");
    }

    @Test
    void getPrometheusWithoutBearerTokenReturnsOk() {
        webTestClient.get()
                .uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> body.contains("jvm_memory_used_bytes"));
    }

    @Test
    void getMetricsWithoutBearerTokenReturnsUnauthorized() {
        webTestClient.get()
                .uri("/actuator/metrics")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @TestConfiguration
    static class MeterRegistryTestConfig {
        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @RestController
    static class TestActuatorController {
        @GetMapping("/actuator/prometheus")
        String prometheus() {
            return """
                    # HELP jvm_memory_used_bytes Used heap memory
                    # TYPE jvm_memory_used_bytes gauge
                    jvm_memory_used_bytes{area="heap"} 123456789
                    # HELP jvm_memory_max_bytes Max heap memory
                    # TYPE jvm_memory_max_bytes gauge
                    jvm_memory_max_bytes{area="heap"} 987654321
                    """;
        }

        @GetMapping("/actuator/metrics")
        String metrics() {
            return """
                    # HELP jvm_memory_used_bytes Used heap memory
                    # TYPE jvm_memory_used_bytes gauge
                    jvm_memory_used_bytes{area="heap"} 123456789
                    # HELP jvm_memory_max_bytes Max heap memory
                    # TYPE jvm_memory_max_bytes gauge
                    jvm_memory_max_bytes{area="heap"} 987654321
                    """;
        }
    }
}
