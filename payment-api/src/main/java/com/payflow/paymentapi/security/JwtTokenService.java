package com.payflow.paymentapi.security;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Service;

@Service
public class JwtTokenService {

    private static final String ISSUER = "payflow-api";
    private static final long EXPIRATION_SECONDS = 15 * 60;

    private final SecretKey signingKey;

    public JwtTokenService(SecretKey signingKey) {
        this.signingKey = signingKey;
    }

    public String generateToken(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID cannot be null");
        }

        Instant issuedAt = Instant.now();
        Instant expiration = issuedAt.plusSeconds(EXPIRATION_SECONDS);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(ISSUER)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiration))
                .claim("roles", List.of("USER"))
                .build();

        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.HS256)
                .build();
        SignedJWT signedJwt = new SignedJWT(header, claims);

        try {
            signedJwt.sign(new MACSigner(signingKey));
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to sign JWT", exception);
        }

        return signedJwt.serialize();
    }
}
