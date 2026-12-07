package br.univates.medicalfield.clinical.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class ValidationTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-12-07");

    // --- pessoa -----------------------------------------------------------

    @Test
    void validPatientHasNoErrors() {
        assertThat(Fixtures.patient().validate(TODAY)).isEmpty();
    }

    @Test
    void patientIsNormalized() {
        NewPatient p = new NewPatient(null, "  Juliana  ", null, null, null, " ", "", null, null, null, null);
        assertThat(p.name()).isEqualTo("Juliana");
        assertThat(p.sex()).isEqualTo("unknown");
        assertThat(p.cpf()).isNull();
        assertThat(p.cns()).isNull();
    }

    @Test
    void unidentifiedVictimIsValid() {
        NewPatient p = new NewPatient(null, "Não identificado", null, 30, null, null, null, null, null, null, null);
        assertThat(p.validate(TODAY)).isEmpty();
    }

    @Test
    void patientErrorsAreReportedPerField() {
        NewPatient p = new NewPatient(null, " ", TODAY.plusDays(1), 131, "other", "123", "12", null, "not-an-email",
                null, null);
        assertThat(p.validate(TODAY)).containsExactlyInAnyOrder(
                "name: is required",
                "birth_date: must not be in the future",
                "estimated_age: must be between 0 and 130",
                "sex: must be one of [male, female, unknown]",
                "cpf: must have 11 digits",
                "cns: must have 15 digits",
                "email: is invalid");
    }

    @Test
    void patientNameTooLong() {
        NewPatient p = new NewPatient(null, "x".repeat(201), null, null, null, null, null, null, null, null, null);
        assertThat(p.validate(TODAY)).containsExactly("name: must have at most 200 characters");
    }

    // --- prontuário -------------------------------------------------------

    @Test
    void validMedicalRecordHasNoErrors() {
        assertThat(Fixtures.medicalRecord().validate()).isEmpty();
    }

    @Test
    void medicalRecordListsDefaultToEmpty() {
        NewMedicalRecord r = new NewMedicalRecord(null, Fixtures.PATIENT_ID, null, null, null, null, null);
        assertThat(r.allergies()).isEmpty();
        assertThat(r.comorbidities()).isEmpty();
        assertThat(r.continuousMedications()).isEmpty();
        assertThat(r.validate()).isEmpty();
    }

    @Test
    void medicalRecordListItemsAreTrimmed() {
        NewMedicalRecord r = new NewMedicalRecord(null, Fixtures.PATIENT_ID, null, List.of("  dipirona "), null, null, null);
        assertThat(r.allergies()).containsExactly("dipirona");
    }

    @Test
    void medicalRecordErrors() {
        NewMedicalRecord r = new NewMedicalRecord(null, null, "Z+", List.of(" "), Collections.nCopies(51, "x"),
                List.of("y".repeat(201)), "n".repeat(2001));
        assertThat(r.validate()).containsExactlyInAnyOrder(
                "patient_id: is required",
                "blood_type: must be one of [A+, A-, B+, B-, AB+, AB-, O+, O-]",
                "allergies[0]: must not be blank",
                "comorbidities: must have at most 50 items",
                "continuous_medications[0]: must have at most 200 characters",
                "notes: must have at most 2000 characters");
    }

    // --- atendimento ------------------------------------------------------

    @Test
    void validEncounterHasNoErrors() {
        assertThat(Fixtures.encounter().validate()).isEmpty();
    }

    @Test
    void encounterRequiredFields() {
        NewEncounter e = new NewEncounter(null, null, null, null, null, null, " ", null, null, null, null, null, null,
                null, null);
        assertThat(e.validate()).containsExactlyInAnyOrder(
                "patient_id: is required",
                "started_at: is required",
                "chief_complaint: is required",
                "triage_protocol: is required",
                "triage_color: is required");
        assertThat(e.assessments()).isEmpty();
        assertThat(e.medicationAdministrations()).isEmpty();
    }

    @Test
    void triageColorMustMatchProtocol() {
        NewEncounter manchesterBlack = withTriage("manchester", "black");
        NewEncounter startBlue = withTriage("start", "blue");
        NewEncounter startBlack = withTriage("start", "black");

        assertThat(manchesterBlack.validate())
                .containsExactly("triage_color: must be one of [red, orange, yellow, green, blue] for manchester");
        assertThat(startBlue.validate())
                .containsExactly("triage_color: must be one of [red, yellow, green, black] for start");
        assertThat(startBlack.validate()).isEmpty();
        assertThat(withTriage("cesta", "red").validate()).containsExactly("triage_protocol: must be one of [manchester, start]");
    }

    @Test
    void coordinatesComeInPairsAndInRange() {
        NewEncounter e = Fixtures.encounter();
        NewEncounter onlyLat = new NewEncounter(e.id(), e.patientId(), e.startedAt(), e.location(), e.latitude(), null,
                e.chiefComplaint(), e.triageProtocol(), e.triageColor(), e.destination(), e.notes(), e.correctsId(),
                e.recordedAt(), e.assessments(), e.medicationAdministrations());
        NewEncounter outOfRange = new NewEncounter(e.id(), e.patientId(), e.startedAt(), e.location(),
                new BigDecimal("91"), new BigDecimal("-181"), e.chiefComplaint(), e.triageProtocol(), e.triageColor(),
                e.destination(), e.notes(), e.correctsId(), e.recordedAt(), e.assessments(),
                e.medicationAdministrations());

        assertThat(onlyLat.validate()).containsExactly("longitude: latitude and longitude go together");
        assertThat(outOfRange.validate()).containsExactlyInAnyOrder(
                "latitude: must be between -90 and 90", "longitude: must be between -180 and 180");
    }

    @Test
    void nestedErrorsCarryTheirPath() {
        NewAssessment badVitals = new NewAssessment(null, null, 301, null, null, null, 101, new BigDecimal("50.0"),
                null, 11, 4, null, null, null);
        NewMedicationAdministration badDose = new NewMedicationAdministration(null, null, null, new BigDecimal("0"),
                "kg", "nasal", null);
        NewEncounter e = withChildren(List.of(Fixtures.assessment(), badVitals), List.of(badDose));

        assertThat(e.validate()).containsExactlyInAnyOrder(
                "assessments[1].measured_at: is required",
                "assessments[1].systolic_bp: must be between 0 and 300",
                "assessments[1].spo2: must be between 0 and 100",
                "assessments[1].temperature: must be between 25 and 45",
                "assessments[1].pain_score: must be between 0 and 10",
                "assessments[1].glasgow: eye, verbal and motor go together",
                "medication_administrations[0].medication_id: is required",
                "medication_administrations[0].administered_at: is required",
                "medication_administrations[0].dose: must be greater than 0",
                "medication_administrations[0].dose_unit: must be one of [mg, mcg, g, mL, IU, drops, puffs]",
                "medication_administrations[0].route: must be one of [intravenous, intramuscular, subcutaneous, oral, sublingual, intraosseous, inhalation, intranasal, topical, rectal]");
    }

    @Test
    void assessmentNeedsAtLeastOneMeasurement() {
        NewAssessment empty = new NewAssessment(null, Fixtures.STARTED, null, null, null, null, null, null, null, null,
                null, null, null, "sem medidas");
        assertThat(withChildren(List.of(empty), List.of()).validate())
                .containsExactly("assessments[0]: must have at least one measurement");
    }

    @Test
    void glasgowRanges() {
        NewAssessment a = new NewAssessment(null, Fixtures.STARTED, null, null, null, null, null, null, null, null, 0,
                6, 7, null);
        assertThat(withChildren(List.of(a), List.of()).validate()).containsExactlyInAnyOrder(
                "assessments[0].glasgow_eye: must be between 1 and 4",
                "assessments[0].glasgow_verbal: must be between 1 and 5",
                "assessments[0].glasgow_motor: must be between 1 and 6");
    }

    @Test
    void doseLimits() {
        NewMedicationAdministration tooPrecise = new NewMedicationAdministration(null, Fixtures.MEDICATION_ID,
                Fixtures.STARTED, new BigDecimal("0.0001"), "mg", "oral", null);
        NewMedicationAdministration tooLarge = new NewMedicationAdministration(null, Fixtures.MEDICATION_ID,
                Fixtures.STARTED, new BigDecimal("10000000"), "mg", "oral", null);
        assertThat(withChildren(List.of(), List.of(tooPrecise, tooLarge)).validate()).containsExactlyInAnyOrder(
                "medication_administrations[0].dose: must have at most 3 decimal places",
                "medication_administrations[1].dose: must be less than 10000000");
    }

    @Test
    void duplicatedChildIdsAreRejected() {
        UUID same = UUID.randomUUID();
        NewAssessment a = Fixtures.assessment();
        NewAssessment a1 = new NewAssessment(same, a.measuredAt(), a.systolicBp(), null, null, null, null, null, null,
                null, null, null, null, null);
        assertThat(withChildren(List.of(a1, a1), List.of()).validate())
                .containsExactly("assessments[1].id: duplicated in the request");
    }

    private static NewEncounter withTriage(String protocol, String color) {
        NewEncounter e = Fixtures.encounter();
        return new NewEncounter(e.id(), e.patientId(), e.startedAt(), e.location(), e.latitude(), e.longitude(),
                e.chiefComplaint(), protocol, color, e.destination(), e.notes(), e.correctsId(), e.recordedAt(),
                e.assessments(), e.medicationAdministrations());
    }

    private static NewEncounter withChildren(List<NewAssessment> assessments, List<NewMedicationAdministration> meds) {
        NewEncounter e = Fixtures.encounter();
        return new NewEncounter(e.id(), e.patientId(), e.startedAt(), e.location(), e.latitude(), e.longitude(),
                e.chiefComplaint(), e.triageProtocol(), e.triageColor(), e.destination(), e.notes(), e.correctsId(),
                e.recordedAt(), assessments, meds);
    }
}
