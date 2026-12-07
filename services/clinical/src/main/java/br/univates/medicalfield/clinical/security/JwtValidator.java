package br.univates.medicalfield.clinical.security;

import java.nio.charset.StandardCharsets;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;

/**
 * Valida o JWT emitido pelo auth com a chave compartilhada (JWT_SECRET), sem chamar o auth.
 * Espelha as regras do Go (services/auth/internal/token): só HS256, issuer
 * "medicalfield-auth", "exp" obrigatório, "iat" não pode estar no futuro e "sub" não vazio.
 */
public class JwtValidator {

    public static final String ISSUER = "medicalfield-auth";

    /** 256 bits, o mínimo para HS256 (mesma regra do config do auth). */
    public static final int MIN_SECRET_BYTES = 32;

    private final JWTVerifier verifier;

    public JwtValidator(String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT_SECRET must have at least " + MIN_SECRET_BYTES + " bytes");
        }
        // Algoritmo fixo: um token com "alg" diferente (none, HS512, RS256) é recusado.
        this.verifier = JWT.require(Algorithm.HMAC256(secret))
                .withIssuer(ISSUER)
                .withClaimPresence("exp")
                .build();
    }

    public AuthenticatedProfessional validate(String raw) {
        DecodedJWT jwt;
        try {
            jwt = verifier.verify(raw);
        } catch (JWTVerificationException | IllegalArgumentException e) {
            throw new InvalidTokenException("invalid token", e);
        }
        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new InvalidTokenException("missing subject", null);
        }
        return new AuthenticatedProfessional(subject, jwt.getClaim("role").asString(),
                jwt.getClaim("name").asString(), jwt.getClaim("registration_type").asString());
    }
}
