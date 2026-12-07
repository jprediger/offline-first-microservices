package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Requisições válidas; cada teste muda só o campo que interessa. */
public final class Fixtures {

    public static final UUID PATIENT_ID = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001");
    public static final UUID MEDICATION_ID = UUID.fromString("5f1b2c3d-0000-4000-8000-000000000001");
    public static final OffsetDateTime STARTED = OffsetDateTime.parse("2026-12-07T10:00:00-03:00");

    private Fixtures() {
    }

    public static NewPatient patient() {
        return new NewPatient(null, "Marcos Pereira", java.time.LocalDate.parse("1971-03-14"), null, "male",
                "52998224725", null, "51999990001", "marcos@example.com", "Lúcia Pereira", "51999990002");
    }

    public static NewMedicalRecord medicalRecord() {
        return new NewMedicalRecord(null, PATIENT_ID, "O+", List.of("dipirona"), List.of("hipertensão arterial"),
                List.of("losartana 50 mg"), null);
    }

    public static NewAssessment assessment() {
        return new NewAssessment(null, STARTED.plusMinutes(2), 150, 95, 110, 22, 94, new BigDecimal("36.8"), 140, 7,
                4, 5, 6, null);
    }

    public static NewMedicationAdministration administration() {
        return new NewMedicationAdministration(null, MEDICATION_ID, STARTED.plusMinutes(5), new BigDecimal("100"),
                "mg", "oral", null);
    }

    public static NewEncounter encounter() {
        return new NewEncounter(null, PATIENT_ID, STARTED, "BR-386, km 350", new BigDecimal("-29.467100"),
                new BigDecimal("-51.961300"), "Dor torácica", "manchester", "orange", "Hospital Bruno Born", null,
                null, null, List.of(assessment()), List.of(administration()));
    }
}
