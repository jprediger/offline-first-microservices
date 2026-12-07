package br.univates.medicalfield.clinical.security;

import static br.univates.medicalfield.clinical.security.JwtTestTokens.SECRET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;

class JwtValidatorTest {

    private final JwtValidator validator = new JwtValidator(SECRET);

    @Test
    void acceptsTokenIssuedByGoAuthService() {
        AuthenticatedProfessional p = validator.validate(JwtTestTokens.ISSUED_BY_GO);

        assertThat(p.registration()).isEqualTo("CRM12345");
        assertThat(p.role()).isEqualTo("physician");
        assertThat(p.name()).isEqualTo("Dra. Helena Martins");
        assertThat(p.registrationType()).isEqualTo("crm");
    }

    @Test
    void acceptsFreshToken() {
        assertThat(validator.validate(JwtTestTokens.valid("COREN54321")).registration()).isEqualTo("COREN54321");
    }

    @Test
    void rejectsWrongSignature() {
        String forged = base().sign(Algorithm.HMAC256("ffffffffffffffffffffffffffffffff"));
        assertThatThrownBy(() -> validator.validate(forged)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsOtherHmacAlgorithm() {
        String hs512 = base().sign(Algorithm.HMAC512(SECRET));
        assertThatThrownBy(() -> validator.validate(hs512)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsAlgNone() {
        String none = base().sign(Algorithm.none());
        assertThatThrownBy(() -> validator.validate(none)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsAlgNoneWithValidLookingSignature() {
        // Cabeçalho trocado para "none" mantendo a assinatura HS256 original.
        String valid = JwtTestTokens.valid("CRM12345");
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes());
        String tampered = header + valid.substring(valid.indexOf('.'));
        assertThatThrownBy(() -> validator.validate(tampered)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsWrongIssuer() {
        String token = base().withIssuer("someone-else").sign(Algorithm.HMAC256(SECRET));
        assertThatThrownBy(() -> validator.validate(token)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsMissingExpiration() {
        String token = JWT.create().withIssuer(JwtValidator.ISSUER).withSubject("CRM12345")
                .withIssuedAt(Instant.now()).sign(Algorithm.HMAC256(SECRET));
        assertThatThrownBy(() -> validator.validate(token)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsExpired() {
        Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
        String token = base().withIssuedAt(past).withExpiresAt(past.plus(1, ChronoUnit.HOURS))
                .sign(Algorithm.HMAC256(SECRET));
        assertThatThrownBy(() -> validator.validate(token)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsMissingSubject() {
        Instant now = Instant.now();
        String token = JWT.create().withIssuer(JwtValidator.ISSUER).withIssuedAt(now)
                .withExpiresAt(now.plus(1, ChronoUnit.HOURS)).sign(Algorithm.HMAC256(SECRET));
        assertThatThrownBy(() -> validator.validate(token)).isInstanceOf(InvalidTokenException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "a.b.c", "eyJhbGciOiJIUzI1NiJ9.e30."})
    void rejectsGarbage(String raw) {
        assertThatThrownBy(() -> validator.validate(raw)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void refusesShortSecret() {
        assertThatThrownBy(() -> new JwtValidator("curto")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    private static com.auth0.jwt.JWTCreator.Builder base() {
        Instant now = Instant.now();
        return JWT.create().withIssuer(JwtValidator.ISSUER).withSubject("CRM12345")
                .withIssuedAt(now).withExpiresAt(now.plus(1, ChronoUnit.HOURS));
    }
}
