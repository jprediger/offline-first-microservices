package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Avaliação (sinais vitais + Glasgow) dentro do POST /atendimento. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record NewAssessment(
        UUID id,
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
        String notes) {

    public NewAssessment {
        notes = Checks.clean(notes);
    }

    void validate(Checks c) {
        c.required("measured_at", measuredAt);
        c.range("systolic_bp", systolicBp, 0, 300);
        c.range("diastolic_bp", diastolicBp, 0, 200);
        c.range("heart_rate", heartRate, 0, 300);
        c.range("respiratory_rate", respiratoryRate, 0, 80);
        c.range("spo2", spo2, 0, 100);
        c.range("temperature", temperature, 25, 45);
        c.maxScale("temperature", temperature, 1); // numeric(4,1)
        c.range("blood_glucose", bloodGlucose, 0, 1000);
        c.range("pain_score", painScore, 0, 10);

        long glasgowParts = Arrays.asList(glasgowEye, glasgowVerbal, glasgowMotor).stream()
                .filter(Objects::nonNull).count();
        if (glasgowParts != 0 && glasgowParts != 3) {
            c.add("glasgow", "eye, verbal and motor go together");
        }
        c.range("glasgow_eye", glasgowEye, 1, 4);
        c.range("glasgow_verbal", glasgowVerbal, 1, 5);
        c.range("glasgow_motor", glasgowMotor, 1, 6);

        boolean anyMeasurement = Arrays.asList(systolicBp, diastolicBp, heartRate, respiratoryRate, spo2,
                temperature, bloodGlucose, painScore, glasgowEye).stream().anyMatch(Objects::nonNull);
        if (!anyMeasurement) {
            c.add("", "must have at least one measurement");
        }
        c.maxLength("notes", notes, Checks.MAX_TEXT);
    }

    /** Escala de Glasgow (3 a 15), ou null se não foi registrada. */
    public Integer glasgowTotal() {
        if (glasgowEye == null || glasgowVerbal == null || glasgowMotor == null) {
            return null;
        }
        return glasgowEye + glasgowVerbal + glasgowMotor;
    }
}
