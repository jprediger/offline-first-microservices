package br.univates.medicalfield.clinical.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import br.univates.medicalfield.clinical.sync.strategy.ConflictResolutionStrategy;
import br.univates.medicalfield.clinical.sync.strategy.ConflictStrategies;

/** Escolhe a estratégia de conflito pela configuração (SYNC_STRATEGY). Nome desconhecido: o serviço não sobe. */
@Configuration(proxyBeanMethods = false)
class SyncConfig {

    private static final Logger log = LoggerFactory.getLogger(SyncConfig.class);

    @Bean
    ConflictResolutionStrategy conflictResolutionStrategy(
            @Value("${medicalfield.sync.strategy:last-write-wins}") String name) {
        ConflictResolutionStrategy strategy = ConflictStrategies.select(ConflictStrategies.ALL, name);
        log.info("estratégia de conflito do sync: {}", strategy.name());
        return strategy;
    }
}
