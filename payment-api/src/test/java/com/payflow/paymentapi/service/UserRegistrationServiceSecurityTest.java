package com.payflow.paymentapi.service;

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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class UserRegistrationServiceSecurityTest {

    @Test
    void successfulRegistrationStoresEncodedPasswordAndReturnsResponse() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        Mockito.when(userRepository.findByEmail("secure@example.com"))
                .thenReturn(Mono.empty());

        String bcryptHash = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";
        Mockito.when(passwordEncoder.encode("StrongPass123"))
                .thenReturn(bcryptHash);
        Mockito.when(userRepository.save(Mockito.any(User.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.register(new RegisterRequest(
                        "  Secure@Example.com  ",
                        "StrongPass123")))
                .assertNext(response -> {
                    assertNotNull(response.id());
                    assertEquals("secure@example.com", response.email());
                    assertNotNull(response.createdAt());
                })
                .verifyComplete();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        Mockito.verify(passwordEncoder).encode("StrongPass123");
        Mockito.verify(userRepository).save(userCaptor.capture());

        User savedUser = userCaptor.getValue();
        assertEquals(bcryptHash, savedUser.getPasswordHash());
        assertNotEquals("StrongPass123", savedUser.getPasswordHash());
        assertEquals("USER", savedUser.getRole());
    }

    @Test
    void duplicateEmailFromConcurrentSaveEmitsEmailAlreadyExistsException() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        UserRegistrationService service = new UserRegistrationService(
                userRepository,
                passwordEncoder);

        Mockito.when(userRepository.findByEmail("duplicate@example.com"))
                .thenReturn(Mono.empty());
        Mockito.when(passwordEncoder.encode("StrongPass123"))
                .thenReturn("$2a$10$encodedHash");
        Mockito.when(userRepository.save(Mockito.any(User.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("duplicate email")));

        StepVerifier.create(service.register(new RegisterRequest(
                        " Duplicate@Example.com ",
                        "StrongPass123")))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(EmailAlreadyExistsException.class, error))
                .verify();

        Mockito.verify(passwordEncoder).encode("StrongPass123");
        Mockito.verify(userRepository).save(Mockito.any(User.class));
    }
}
