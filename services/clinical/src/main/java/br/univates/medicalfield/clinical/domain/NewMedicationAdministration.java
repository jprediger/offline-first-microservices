package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Medicamento administrado, dentro do POST /atendimento. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record NewMedicationAdministration(
        UUID id,
        UUID medicationId,
        OffsetDateTime administeredAt,
        BigDecimal dose,
        String doseUnit,
        String route,
        String notes) {

    /** numeric(10,3): até 9.999.999,999. */
    private static final BigDecimal MAX_DOSE = new BigDecimal("10000000");

    public NewMedicationAdministration {
        doseUnit = Checks.clean(doseUnit);
        route = Checks.clean(route);
        notes = Checks.clean(notes);
    }

    void validate(Checks c) {
        c.required("medication_id", medicationId);
        c.required("administered_at", administeredAt);
        c.required("dose", dose);
        if (dose != null) {
            if (dose.signum() <= 0) {
                c.add("dose", "must be greater than 0");
            } else if (dose.compareTo(MAX_DOSE) >= 0) {
                c.add("dose", "must be less than 10000000");
            } else {
                c.maxScale("dose", dose, 3); // numeric(10,3)
            }
        }
        c.required("dose_unit", doseUnit);
        c.oneOf("dose_unit", doseUnit, Vocabulary.DOSE_UNITS);
        c.required("route", route);
        c.oneOf("route", route, Vocabulary.ROUTES);
        c.maxLength("notes", notes, Checks.MAX_TEXT);
    }
}
