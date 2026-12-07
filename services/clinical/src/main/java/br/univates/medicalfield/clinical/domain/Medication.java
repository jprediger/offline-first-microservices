package br.univates.medicalfield.clinical.domain;

import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Medicamento (dado de apoio, inserido direto no banco). active = false: desativado, mas vai no pull. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record Medication(UUID id, String name, String activeIngredient, String presentation, String defaultRoute,
        boolean active) {
}
