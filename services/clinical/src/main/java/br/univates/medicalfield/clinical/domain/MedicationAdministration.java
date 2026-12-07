package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Medicação administrada (clinical.medication_administration). medication_name vem do JOIN. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record MedicationAdministration(
        UUID id,
        UUID encounterId,
        UUID medicationId,
        String medicationName,
        String professionalId,
        OffsetDateTime administeredAt,
        BigDecimal dose,
        String doseUnit,
        String route,
        String notes,
        OffsetDateTime recordedAt) {
}
