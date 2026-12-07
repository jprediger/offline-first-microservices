package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Atendimento gravado, com avaliações e medicações. patient_name vem do JOIN nas leituras. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record Encounter(
        UUID id,
        UUID patientId,
        String patientName,
        String professionalId,
        OffsetDateTime startedAt,
        String location,
        BigDecimal latitude,
        BigDecimal longitude,
        String chiefComplaint,
        String triageProtocol,
        String triageColor,
        String destination,
        String notes,
        UUID correctsId,
        OffsetDateTime recordedAt,
        OffsetDateTime receivedAt,
        List<Assessment> assessments,
        List<MedicationAdministration> medicationAdministrations) {
}
