package br.univates.medicalfield.clinical.domain;

import java.time.LocalDate;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Identificação da pessoa embutida nas listagens de prontuário. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PatientSummary(UUID id, String name, LocalDate birthDate, Integer estimatedAge, String sex) {
}
