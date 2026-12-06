package com.payflow.paymentapi.service;

import java.util.Locale;

import com.payflow.paymentapi.dto.auth.LoginRequest;
import com.payflow.paymentapi.dto.auth.LoginResponse;
import com.payflow.paymentapi.exception.InvalidCredentialsException;
import com.payflow.paymentapi.repository.UserRepository;
import com.payflow.paymentapi.security.JwtTokenService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class UserLoginService {

    private static final String TOKEN_TYPE = "Bearer";
    private static final long EXPIRES_IN = 900L;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;

    public UserLoginService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
    }

    public Mono<LoginResponse> login(LoginRequest request) {
        if (request == null) {
            return Mono.error(new InvalidCredentialsException());
        }

        String normalizedEmail = normalizeEmail(request.email());
        if (normalizedEmail.isBlank()
                || request.password() == null
                || request.password().isBlank()) {
            return Mono.error(new InvalidCredentialsException());
        }

        return userRepository.findByEmail(normalizedEmail)
                .switchIfEmpty(Mono.error(new InvalidCredentialsException()))
                .flatMap(user -> {
                    if (!passwordEncoder.matches(
                            request.password(),
                            user.getPasswordHash())) {
                        return Mono.error(new InvalidCredentialsException());
                    }

                    String accessToken = jwtTokenService.generateToken(user.getId());
                    return Mono.just(new LoginResponse(
                            accessToken,
                            TOKEN_TYPE,
                            EXPIRES_IN));
                });
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            return "";
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
