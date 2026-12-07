package br.univates.medicalfield.clinical.security;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;

/** Tokens de teste assinados como o auth (Go) assina. */
public final class JwtTestTokens {

    public static final String SECRET = "0123456789abcdef0123456789abcdef";

    /**
     * Emitido pelo token.Manager do auth (Go) com SECRET, válido até 2099.
     * Teste de contrato entre linguagens: se o formato do Go mudar, este token para de valer.
     */
    public static final String ISSUED_BY_GO =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoicGh5c2ljaWFuIiwibmFtZSI6IkRyYS4gSGVsZW5hIE1hcnRpbnMiLCJyZWdpc3RyYXRpb25fdHlwZSI6ImNybSIsImlzcyI6Im1lZGljYWxmaWVsZC1hdXRoIiwic3ViIjoiQ1JNMTIzNDUiLCJleHAiOjQwNzA5MDg4MDAsImlhdCI6MTc2NzIyNTYwMH0.4vNnm8rFPcW6dGO2FaGhx-mHPeOdtrPjI_s350gNfZM";

    private JwtTestTokens() {
    }

    public static String valid(String registration) {
        Instant now = Instant.now();
        return JWT.create()
                .withIssuer(JwtValidator.ISSUER)
                .withSubject(registration)
                .withClaim("role", "physician")
                .withClaim("name", "Dra. Helena Martins")
                .withClaim("registration_type", "crm")
                .withIssuedAt(now)
                .withExpiresAt(now.plus(1, ChronoUnit.HOURS))
                .sign(Algorithm.HMAC256(SECRET));
    }
}
