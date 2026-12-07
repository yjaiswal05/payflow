package com.payflow.paymentapi.filter;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.WebFilterChain;

import com.payflow.paymentapi.service.RedisRateLimitResult;
import com.payflow.paymentapi.service.RedisRateLimitService;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaymentRateLimitWebFilterTest {

    @Test
    void allowedPaymentRequestSetsRemainingHeaderAndContinues() {
        RedisRateLimitService redisRateLimitService =
                Mockito.mock(RedisRateLimitService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentRateLimitWebFilter filter =
                new PaymentRateLimitWebFilter(redisRateLimitService, meterRegistry);

        UUID userId = UUID.randomUUID();
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject(userId.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(jwt);

        Mockito.when(redisRateLimitService.checkLimit(
                        "rate-limit:payments:" + userId,
                        60L,
                        30L))
                .thenReturn(Mono.just(new RedisRateLimitResult(
                        true,
                        3L,
                        27L,
                        0L)));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(
                        HttpMethod.POST,
                        "/api/v1/payments"));

        WebFilterChain chain = webExchange -> {
            webExchange.getResponse().setStatusCode(HttpStatus.CREATED);
            return webExchange.getResponse().setComplete();
        };

        Mono<Void> request = filter.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder
                        .withSecurityContext(Mono.just(
                                new SecurityContextImpl(authentication))));

        StepVerifier.create(request)
                .verifyComplete();

        assertEquals(HttpStatus.CREATED,
                exchange.getResponse().getStatusCode());
        assertEquals("27",
                exchange.getResponse().getHeaders()
                        .getFirst("X-RateLimit-Remaining"));

        Mockito.verify(redisRateLimitService).checkLimit(
                "rate-limit:payments:" + userId,
                60L,
                30L);
        assertEquals(1.0,
                meterRegistry.get("payment.rate_limit.allowed")
                        .tag("endpoint", "/api/v1/payments")
                        .counter()
                        .count());
    }

    @Test
    void rejectedPaymentRequestReturns429WithoutContinuing() {
        RedisRateLimitService redisRateLimitService =
                Mockito.mock(RedisRateLimitService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentRateLimitWebFilter filter =
                new PaymentRateLimitWebFilter(redisRateLimitService, meterRegistry);

        UUID userId = UUID.randomUUID();
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject(userId.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(jwt);

        Mockito.when(redisRateLimitService.checkLimit(
                        "rate-limit:payments:" + userId,
                        60L,
                        30L))
                .thenReturn(Mono.just(new RedisRateLimitResult(
                        false,
                        31L,
                        0L,
                        42L)));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(
                        HttpMethod.POST,
                        "/api/v1/payments"));

        WebFilterChain chain = Mockito.mock(WebFilterChain.class);

        Mono<Void> request = filter.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder
                        .withSecurityContext(Mono.just(
                                new SecurityContextImpl(authentication))));

        StepVerifier.create(request)
                .verifyComplete();

        assertEquals(HttpStatus.TOO_MANY_REQUESTS,
                exchange.getResponse().getStatusCode());
        assertEquals("42",
                exchange.getResponse().getHeaders()
                        .getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals("0",
                exchange.getResponse().getHeaders()
                        .getFirst("X-RateLimit-Remaining"));

        Mockito.verify(redisRateLimitService).checkLimit(
                "rate-limit:payments:" + userId,
                60L,
                30L);
        Mockito.verify(chain, Mockito.never()).filter(exchange);
        assertEquals(1.0,
                meterRegistry.get("payment.rate_limit.rejected")
                        .tag("endpoint", "/api/v1/payments")
                        .counter()
                        .count());
    }

    @Test
    void getPaymentsBypassesRateLimiter() {
        RedisRateLimitService redisRateLimitService =
                Mockito.mock(RedisRateLimitService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentRateLimitWebFilter filter =
                new PaymentRateLimitWebFilter(redisRateLimitService, meterRegistry);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.GET, "/api/v1/payments"));

        WebFilterChain chain = webExchange -> {
            webExchange.getResponse().setStatusCode(HttpStatus.OK);
            return webExchange.getResponse().setComplete();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertEquals(HttpStatus.OK, exchange.getResponse().getStatusCode());
        Mockito.verifyNoInteractions(redisRateLimitService);
    }

    @Test
    void loginBypassesRateLimiter() {
        RedisRateLimitService redisRateLimitService =
                Mockito.mock(RedisRateLimitService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentRateLimitWebFilter filter =
                new PaymentRateLimitWebFilter(redisRateLimitService, meterRegistry);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.POST, "/api/v1/auth/login"));

        WebFilterChain chain = webExchange -> {
            webExchange.getResponse().setStatusCode(HttpStatus.OK);
            return webExchange.getResponse().setComplete();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertEquals(HttpStatus.OK, exchange.getResponse().getStatusCode());
        Mockito.verifyNoInteractions(redisRateLimitService);
    }

    @Test
    void redisFailureReturns503WithoutContinuing() {
        RedisRateLimitService redisRateLimitService =
                Mockito.mock(RedisRateLimitService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentRateLimitWebFilter filter =
                new PaymentRateLimitWebFilter(redisRateLimitService, meterRegistry);

        UUID userId = UUID.randomUUID();
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject(userId.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(jwt);

        Mockito.when(redisRateLimitService.checkLimit(
                        "rate-limit:payments:" + userId,
                        60L,
                        30L))
                .thenReturn(Mono.error(new RuntimeException("internal Redis details")));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.POST, "/api/v1/payments"));

        WebFilterChain chain = Mockito.mock(WebFilterChain.class);

        Mono<Void> request = filter.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder
                        .withSecurityContext(Mono.just(
                                new SecurityContextImpl(authentication))));

        StepVerifier.create(request).verifyComplete();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                exchange.getResponse().getStatusCode());
        assertEquals("0",
                exchange.getResponse().getHeaders()
                        .getFirst("X-RateLimit-Remaining"));

        Mockito.verify(redisRateLimitService).checkLimit(
                "rate-limit:payments:" + userId,
                60L,
                30L);
        Mockito.verify(chain, Mockito.never()).filter(exchange);
        assertEquals(1.0,
                meterRegistry.get("payment.rate_limit.redis_error")
                        .tag("endpoint", "/api/v1/payments")
                        .counter()
                        .count());
    }
    private void assertAllCountersZero(SimpleMeterRegistry meterRegistry) {
    assertEquals(0.0, meterRegistry.get("payment.rate_limit.allowed")
            .tag("endpoint", "/api/v1/payments").counter().count());

    assertEquals(0.0, meterRegistry.get("payment.rate_limit.rejected")
            .tag("endpoint", "/api/v1/payments").counter().count());

    assertEquals(0.0, meterRegistry.get("payment.rate_limit.redis_error")
            .tag("endpoint", "/api/v1/payments").counter().count());
}
}
