package com.payflow.paymentapi.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import com.payflow.paymentapi.dto.auth.RegisterRequest;
import com.payflow.paymentapi.entity.User;
import com.payflow.paymentapi.exception.EmailAlreadyExistsException;
import com.payflow.paymentapi.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserRegistrationServiceTest {

    @Test
    void successfulRegistrationNormalizesEmailAndCreatesUser() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        Mockito.when(userRepository.findByEmail("user@example.com"))
                .thenReturn(Mono.empty());
        Mockito.when(passwordEncoder.encode("StrongPass123"))
                .thenReturn("encoded-password");
        Mockito.when(userRepository.save(Mockito.any(User.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        RegisterRequest request = new RegisterRequest(
                "  User@Example.COM  ",
                "StrongPass123");

        StepVerifier.create(service.register(request))
                .assertNext(response -> {
                    assertNotNull(response.id());
                    assertEquals("user@example.com", response.email());
                    assertNotNull(response.createdAt());
                })
                .verifyComplete();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        Mockito.verify(passwordEncoder).encode("StrongPass123");
        Mockito.verify(userRepository).save(userCaptor.capture());

        User savedUser = userCaptor.getValue();
        assertEquals("user@example.com", savedUser.getEmail());
        assertEquals("encoded-password", savedUser.getPasswordHash());
        assertEquals("USER", savedUser.getRole());
        assertNotNull(savedUser.getId());
        assertNotNull(savedUser.getCreatedAt());
    }

    @Test
    void existingEmailEmitsConflictWithoutEncodingOrSaving() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        UUID existingId = UUID.randomUUID();
        User existingUser = new User();
        existingUser.setId(existingId);
        existingUser.setEmail("existing@example.com");

        Mockito.when(userRepository.findByEmail("existing@example.com"))
                .thenReturn(Mono.just(existingUser));

        RegisterRequest request = new RegisterRequest(
                " Existing@Example.com ",
                "StrongPass123");

        StepVerifier.create(service.register(request))
                .expectErrorSatisfies(error -> {
                    assertInstanceOf(EmailAlreadyExistsException.class, error);
                    assertTrue(error.getMessage().contains("existing@example.com"));
                })
                .verify();

        Mockito.verifyNoInteractions(passwordEncoder);
        Mockito.verify(userRepository, Mockito.never()).save(Mockito.any(User.class));
    }

    @Test
    void concurrentDuplicateEmitsEmailAlreadyExistsException() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        Mockito.when(userRepository.findByEmail("race@example.com"))
                .thenReturn(Mono.empty());
        Mockito.when(passwordEncoder.encode("StrongPass123"))
                .thenReturn("encoded-password");
        Mockito.when(userRepository.save(Mockito.any(User.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("duplicate email")));

        RegisterRequest request = new RegisterRequest(
                " Race@Example.com ",
                "StrongPass123");

        StepVerifier.create(service.register(request))
                .expectErrorSatisfies(error -> {
                    assertInstanceOf(EmailAlreadyExistsException.class, error);
                    assertTrue(error.getMessage().contains("race@example.com"));
                })
                .verify();

        Mockito.verify(passwordEncoder).encode("StrongPass123");
        Mockito.verify(userRepository).save(Mockito.any(User.class));
    }

    @Test
    void passwordOver72Utf8BytesIsRejectedBeforeRepositoryOrEncoder() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        String password = "€".repeat(25);
        assertTrue(password.getBytes(StandardCharsets.UTF_8).length > 72);

        RegisterRequest request = new RegisterRequest(
                "bytes@example.com",
                password);

        StepVerifier.create(service.register(request))
                .expectErrorSatisfies(error -> {
                    assertInstanceOf(IllegalArgumentException.class, error);
                    assertTrue(error.getMessage().contains("UTF-8 bytes"));
                })
                .verify();

        Mockito.verifyNoInteractions(userRepository);
        Mockito.verifyNoInteractions(passwordEncoder);
    }

    @Test
    void nullRegistrationRequestIsRejected() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        StepVerifier.create(service.register(null))
                .expectErrorSatisfies(error -> {
                    assertInstanceOf(IllegalArgumentException.class, error);
                    assertTrue(error.getMessage().contains("Registration request"));
                })
                .verify();

        Mockito.verifyNoInteractions(userRepository);
        Mockito.verifyNoInteractions(passwordEncoder);
    }

    @Test
    void blankEmailAndPasswordAreRejected() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        StepVerifier.create(service.register(new RegisterRequest("   ", "StrongPass123")))
                .expectErrorSatisfies(error -> {
                    assertInstanceOf(IllegalArgumentException.class, error);
                    assertTrue(error.getMessage().contains("Email"));
                })
                .verify();

        StepVerifier.create(service.register(new RegisterRequest("user@example.com", "   ")))
                .expectErrorSatisfies(error -> {
                    assertInstanceOf(IllegalArgumentException.class, error);
                    assertTrue(error.getMessage().contains("Password"));
                })
                .verify();

        Mockito.verifyNoInteractions(userRepository);
        Mockito.verifyNoInteractions(passwordEncoder);
    }
}
