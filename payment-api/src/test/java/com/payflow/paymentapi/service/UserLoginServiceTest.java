package com.payflow.paymentapi.service;

import java.util.UUID;

import com.payflow.paymentapi.dto.auth.LoginRequest;
import com.payflow.paymentapi.entity.User;
import com.payflow.paymentapi.exception.InvalidCredentialsException;
import com.payflow.paymentapi.repository.UserRepository;
import com.payflow.paymentapi.security.JwtTokenService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class UserLoginServiceTest {

    private static final String DUMMY_BCRYPT_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    @Test
    void existingUserWithIncorrectPasswordEmitsInvalidCredentials() {
        UserRepository userRepository = Mockito.mock(UserRepository.class);
        PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
        JwtTokenService jwtTokenService = Mockito.mock(JwtTokenService.class);
        UserLoginService loginService = new UserLoginService(
                userRepository,
                passwordEncoder,
                jwtTokenService);

        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("user@example.com");
        user.setPasswordHash("stored-password-hash");

        Mockito.when(userRepository.findByEmail("user@example.com"))
                .thenReturn(Mono.just(user));
        Mockito.when(passwordEncoder.matches("WrongPassword123", "stored-password-hash"))
                .thenReturn(false);

        LoginRequest request = new LoginRequest(
                " User@Example.com ",
                "WrongPassword123");

        StepVerifier.create(loginService.login(request))
                .expectErrorSatisfies(error ->
                        assertInstanceOf(InvalidCredentialsException.class, error))
                .verify();

        Mockito.verify(passwordEncoder).matches("WrongPassword123", "stored-password-hash");
        Mockito.verifyNoInteractions(jwtTokenService);
    }

    @Test
    void unknownEmailEmitsInvalidCredentials() {
        for (boolean dummyMatches : new boolean[] { false, true }) {
            UserRepository userRepository = Mockito.mock(UserRepository.class);
            PasswordEncoder passwordEncoder = Mockito.mock(PasswordEncoder.class);
            JwtTokenService jwtTokenService = Mockito.mock(JwtTokenService.class);
            UserLoginService loginService = new UserLoginService(
                    userRepository,
                    passwordEncoder,
                    jwtTokenService);

            Mockito.when(userRepository.findByEmail("unknown@example.com"))
                    .thenReturn(Mono.empty());
            Mockito.when(passwordEncoder.matches("AnyPassword123", DUMMY_BCRYPT_HASH))
                    .thenReturn(dummyMatches);

            LoginRequest request = new LoginRequest(
                    " Unknown@Example.com ",
                    "AnyPassword123");

            StepVerifier.create(loginService.login(request))
                    .expectErrorSatisfies(error ->
                            assertInstanceOf(InvalidCredentialsException.class, error))
                    .verify();

            Mockito.verify(passwordEncoder, Mockito.times(1))
                    .matches("AnyPassword123", DUMMY_BCRYPT_HASH);
            Mockito.verifyNoInteractions(jwtTokenService);
        }
    }
}
