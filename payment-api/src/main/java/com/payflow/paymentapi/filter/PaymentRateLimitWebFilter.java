package com.payflow.paymentapi.filter;

import java.util.Optional;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import com.payflow.paymentapi.service.RedisRateLimitResult;
import com.payflow.paymentapi.service.RedisRateLimitService;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

public class PaymentRateLimitWebFilter implements WebFilter {

    private static final long WINDOW_SECONDS = 60L;
    private static final long MAX_REQUESTS = 30L;

    private final RedisRateLimitService redisRateLimitService;
    private final Counter allowedCounter;
    private final Counter rejectedCounter;
    private final Counter redisErrorCounter;

    public PaymentRateLimitWebFilter(
            RedisRateLimitService redisRateLimitService,
            MeterRegistry meterRegistry) {
        this.redisRateLimitService = redisRateLimitService;
        this.allowedCounter = Counter.builder("payment.rate_limit.allowed")
                .tag("endpoint", "/api/v1/payments")
                .register(meterRegistry);
        this.rejectedCounter = Counter.builder("payment.rate_limit.rejected")
                .tag("endpoint", "/api/v1/payments")
                .register(meterRegistry);
        this.redisErrorCounter = Counter.builder("payment.rate_limit.redis_error")
                .tag("endpoint", "/api/v1/payments")
                .register(meterRegistry);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!HttpMethod.POST.equals(exchange.getRequest().getMethod())
                || !"/api/v1/payments".equals(exchange.getRequest().getURI().getPath())) {
            return chain.filter(exchange);
        }

        return ReactiveSecurityContextHolder.getContext()
                .flatMap(securityContext -> {
                    if (!(securityContext.getAuthentication()
                            instanceof JwtAuthenticationToken jwtAuthenticationToken)) {
                        return chain.filter(exchange);
                    }

                    String userId = jwtAuthenticationToken.getToken().getSubject();
                    if (userId == null || userId.isBlank()) {
                        return chain.filter(exchange);
                    }

                    String key = "rate-limit:payments:" + userId;
                    Mono<Optional<RedisRateLimitResult>> rateLimitCheck =
                            redisRateLimitService.checkLimit(
                                            key,
                                            WINDOW_SECONDS,
                                            MAX_REQUESTS)
                                    .map(Optional::of)
                                    .onErrorResume(error -> Mono.just(Optional.empty()));

                    return rateLimitCheck.flatMap(optionalResult -> {
                        if (optionalResult.isEmpty()) {
                            redisErrorCounter.increment();
                            exchange.getResponse().setStatusCode(
                                    HttpStatus.SERVICE_UNAVAILABLE);
                            exchange.getResponse().getHeaders()
                                    .set("X-RateLimit-Remaining", "0");
                            return exchange.getResponse().setComplete();
                        }

                        RedisRateLimitResult result =
                                optionalResult.orElseThrow();
                        if (result.allowed()) {
                            exchange.getResponse().getHeaders()
                                    .set("X-RateLimit-Remaining",
                                            String.valueOf(result.remainingRequests()));
                            allowedCounter.increment();
                            return chain.filter(exchange);
                        }

                        exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                        exchange.getResponse().getHeaders()
                                .set("Retry-After",
                                        String.valueOf(result.retryAfterSeconds()));
                        exchange.getResponse().getHeaders()
                                .set("X-RateLimit-Remaining", "0");
                        rejectedCounter.increment();
                        return exchange.getResponse().setComplete();
                    });
                });
    }
}
