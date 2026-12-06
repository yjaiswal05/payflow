package com.payflow.paymentapi.security;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTokenServiceTest {

    @Test
    void generateTokenCreatesValidHs256JwtWithExpectedClaims() throws Exception {
        byte[] secretBytes = new byte[32];
        Arrays.fill(secretBytes, (byte) 7);
        SecretKey signingKey = new SecretKeySpec(secretBytes, "HmacSHA256");
        JwtTokenService tokenService = new JwtTokenService(signingKey);
        UUID userId = UUID.randomUUID();

        String serializedToken = tokenService.generateToken(userId);

        SignedJWT signedJwt = SignedJWT.parse(serializedToken);
        assertEquals(JWSAlgorithm.HS256, signedJwt.getHeader().getAlgorithm());
        assertTrue(signedJwt.verify(new MACVerifier(signingKey)));

        JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
        assertEquals(userId.toString(), claims.getSubject());
        assertEquals("payflow-api", claims.getIssuer());

        Object rolesClaim = claims.getClaim("roles");
        assertInstanceOf(List.class, rolesClaim);
        assertTrue(((List<?>) rolesClaim).contains("USER"));

        Date issuedAt = claims.getIssueTime();
        Date expiration = claims.getExpirationTime();
        assertTrue(issuedAt != null);
        assertTrue(expiration != null);

        long secondsBetween = (expiration.getTime() - issuedAt.getTime()) / 1000L;
        assertTrue(Math.abs(secondsBetween - (15 * 60)) <= 2,
                "Expiration should be approximately 15 minutes after issued-at");
    }

    @Test
    void generateTokenRejectsNullUserId() {
        byte[] secretBytes = new byte[32];
        Arrays.fill(secretBytes, (byte) 9);
        SecretKey signingKey = new SecretKeySpec(secretBytes, "HmacSHA256");
        JwtTokenService tokenService = new JwtTokenService(signingKey);

        assertThrows(IllegalArgumentException.class,
                () -> tokenService.generateToken(null));
    }
}
