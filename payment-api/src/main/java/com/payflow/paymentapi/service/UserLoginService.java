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
    private static final String DUMMY_BCRYPT_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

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
                .map(user -> new LoginCandidate(user, user.getPasswordHash()))
                .defaultIfEmpty(new LoginCandidate(null, DUMMY_BCRYPT_HASH))
                .flatMap(candidate -> {
                    boolean passwordMatches = passwordEncoder.matches(
                            request.password(),
                            candidate.passwordHash());

                    if (candidate.user() == null || !passwordMatches) {
                        return Mono.error(new InvalidCredentialsException());
                    }

                    String accessToken = jwtTokenService.generateToken(candidate.user().getId());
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

    private record LoginCandidate(
            com.payflow.paymentapi.entity.User user,
            String passwordHash
    ) {
    }
}
