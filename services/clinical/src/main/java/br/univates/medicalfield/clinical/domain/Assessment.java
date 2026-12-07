package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Avaliação gravada (clinical.assessment). glasgow_total é coluna gerada no banco. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record Assessment(
        UUID id,
        UUID encounterId,
        String professionalId,
        OffsetDateTime measuredAt,
        Integer systolicBp,
        Integer diastolicBp,
        Integer heartRate,
        Integer respiratoryRate,
        Integer spo2,
        BigDecimal temperature,
        Integer bloodGlucose,
        Integer painScore,
        Integer glasgowEye,
        Integer glasgowVerbal,
        Integer glasgowMotor,
        Integer glasgowTotal,
        String notes,
        OffsetDateTime recordedAt) {
}
