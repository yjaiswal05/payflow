package com.payflow.paymentapi.controller;

import com.payflow.paymentapi.dto.auth.LoginRequest;
import com.payflow.paymentapi.dto.auth.LoginResponse;
import com.payflow.paymentapi.dto.auth.RegisterRequest;
import com.payflow.paymentapi.dto.auth.RegisterResponse;
import com.payflow.paymentapi.service.UserLoginService;
import com.payflow.paymentapi.service.UserRegistrationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserRegistrationService userRegistrationService;
    private final UserLoginService userLoginService;

    public AuthController(
            UserRegistrationService userRegistrationService,
            UserLoginService userLoginService) {
        this.userRegistrationService = userRegistrationService;
        this.userLoginService = userLoginService;
    }

    @PostMapping("/register")
    public Mono<ResponseEntity<RegisterResponse>> register(
            @Valid @RequestBody RegisterRequest request) {
        return userRegistrationService.register(request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PostMapping("/login")
    public Mono<ResponseEntity<LoginResponse>> login(
            @Valid @RequestBody LoginRequest request) {
        return userLoginService.login(request)
                .map(response -> ResponseEntity.status(HttpStatus.OK).body(response));
    }
}
