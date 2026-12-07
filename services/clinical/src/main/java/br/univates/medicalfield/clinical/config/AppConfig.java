package br.univates.medicalfield.clinical.config;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import br.univates.medicalfield.clinical.security.JwtValidator;

/** Beans de infraestrutura do clinical. */
@Configuration(proxyBeanMethods = false)
public class AppConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Sem JWT_SECRET de pelo menos 32 bytes o serviço não sobe (mesma regra do auth). */
    @Bean
    JwtValidator jwtValidator(@Value("${medicalfield.jwt-secret:}") String secret) {
        return new JwtValidator(secret);
    }
}
