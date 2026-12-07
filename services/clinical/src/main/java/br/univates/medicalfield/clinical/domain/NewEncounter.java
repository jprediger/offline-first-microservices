package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Corpo do POST /atendimento: o atendimento e, na mesma transação, as avaliações e
 * as medicações administradas. Tudo é imutável depois de gravado; uma correção é um
 * atendimento novo com corrects_id apontando para o anterior.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record NewEncounter(
        UUID id,
        UUID patientId,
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
        List<NewAssessment> assessments,
        List<NewMedicationAdministration> medicationAdministrations) {

    public NewEncounter {
        location = Checks.clean(location);
        chiefComplaint = Checks.clean(chiefComplaint);
        triageProtocol = Checks.clean(triageProtocol);
        triageColor = Checks.clean(triageColor);
        destination = Checks.clean(destination);
        notes = Checks.clean(notes);
        assessments = Checks.orEmpty(assessments);
        medicationAdministrations = Checks.orEmpty(medicationAdministrations);
    }

    public List<String> validate() {
        Checks c = new Checks();
        c.required("patient_id", patientId);
        c.required("started_at", startedAt);
        c.maxLength("location", location, 300);
        validateCoordinates(c);
        c.required("chief_complaint", chiefComplaint);
        c.maxLength("chief_complaint", chiefComplaint, 500);
        validateTriage(c);
        c.maxLength("destination", destination, 200);
        c.maxLength("notes", notes, Checks.MAX_TEXT);

        validateChildren(c, "assessments", assessments.size());
        for (int i = 0; i < assessments.size(); i++) {
            NewAssessment a = assessments.get(i);
            Checks nested = c.nested("assessments[" + i + "]");
            if (a == null) {
                nested.add("", "must not be null");
            } else {
                a.validate(nested);
            }
        }
        Checks.uniqueIds(c, "assessments", assessments.stream().map(a -> a == null ? null : a.id()).toList());

        validateChildren(c, "medication_administrations", medicationAdministrations.size());
        for (int i = 0; i < medicationAdministrations.size(); i++) {
            NewMedicationAdministration m = medicationAdministrations.get(i);
            Checks nested = c.nested("medication_administrations[" + i + "]");
            if (m == null) {
                nested.add("", "must not be null");
            } else {
                m.validate(nested);
            }
        }
        Checks.uniqueIds(c, "medication_administrations",
                medicationAdministrations.stream().map(m -> m == null ? null : m.id()).toList());
        return c.errors();
    }

    private void validateCoordinates(Checks c) {
        if ((latitude == null) != (longitude == null)) {
            c.add(latitude == null ? "latitude" : "longitude", "latitude and longitude go together");
            return;
        }
        c.range("latitude", latitude, -90, 90);
        c.range("longitude", longitude, -180, 180);
        c.maxScale("latitude", latitude, 6); // numeric(9,6)
        c.maxScale("longitude", longitude, 6);
    }

    private void validateTriage(Checks c) {
        c.required("triage_protocol", triageProtocol);
        c.required("triage_color", triageColor);
        if (triageProtocol == null) {
            return;
        }
        List<String> colors = Vocabulary.TRIAGE_COLORS.get(triageProtocol);
        if (colors == null) {
            c.add("triage_protocol", "must be one of " + Vocabulary.TRIAGE_PROTOCOLS);
        } else if (triageColor != null && !colors.contains(triageColor)) {
            c.add("triage_color", "must be one of " + colors + " for " + triageProtocol);
        }
    }

    private static void validateChildren(Checks c, String field, int size) {
        if (size > Checks.MAX_LIST) {
            c.add(field, "must have at most " + Checks.MAX_LIST + " items");
        }
    }
}
