package com.payflow.paymentapi.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import com.payflow.paymentapi.dto.auth.RegisterRequest;
import com.payflow.paymentapi.dto.auth.RegisterResponse;
import com.payflow.paymentapi.entity.User;
import com.payflow.paymentapi.exception.EmailAlreadyExistsException;
import com.payflow.paymentapi.repository.UserRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class UserRegistrationService {

    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserRegistrationService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public Mono<RegisterResponse> register(RegisterRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Registration request is required"));
        }

        String normalizedEmail = normalizeEmail(request.email());
        if (normalizedEmail.isBlank()) {
            return Mono.error(new IllegalArgumentException("Email is required"));
        }

        if (request.password() == null || request.password().isBlank()) {
            return Mono.error(new IllegalArgumentException("Password is required"));
        }

        int passwordBytes = request.password().getBytes(StandardCharsets.UTF_8).length;
        if (passwordBytes > MAX_PASSWORD_BYTES) {
            return Mono.error(new IllegalArgumentException(
                    "Password must not exceed " + MAX_PASSWORD_BYTES + " UTF-8 bytes"));
        }

        return userRepository.findByEmail(normalizedEmail)
                .flatMap(existingUser -> Mono.<User>error(
                        new EmailAlreadyExistsException(normalizedEmail)))
                .switchIfEmpty(Mono.defer(() -> {
                    User user = new User();
                    user.setId(UUID.randomUUID());
                    user.setEmail(normalizedEmail);
                    user.setPasswordHash(passwordEncoder.encode(request.password()));
                    user.setRole("USER");
                    user.setCreatedAt(Instant.now());

                    return userRepository.save(user)
                            .onErrorResume(DuplicateKeyException.class, duplicateException ->
                                    Mono.error(new EmailAlreadyExistsException(normalizedEmail)));
                }))
                .map(savedUser -> new RegisterResponse(
                        savedUser.getId(),
                        savedUser.getEmail(),
                        savedUser.getCreatedAt()));
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            return "";
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
