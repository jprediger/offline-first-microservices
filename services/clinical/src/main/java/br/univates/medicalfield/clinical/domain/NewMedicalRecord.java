package br.univates.medicalfield.clinical.domain;

import java.util.List;
import java.util.UUID;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Corpo do POST /prontuario. Um prontuário por pessoa. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record NewMedicalRecord(
        UUID id,
        UUID patientId,
        String bloodType,
        List<String> allergies,
        List<String> comorbidities,
        List<String> continuousMedications,
        String notes) {

    public NewMedicalRecord {
        bloodType = Checks.clean(bloodType);
        allergies = Checks.cleanList(allergies);
        comorbidities = Checks.cleanList(comorbidities);
        continuousMedications = Checks.cleanList(continuousMedications);
        notes = Checks.clean(notes);
    }

    public List<String> validate() {
        Checks c = new Checks();
        c.required("patient_id", patientId);
        c.oneOf("blood_type", bloodType, Vocabulary.BLOOD_TYPES);
        c.textList("allergies", allergies, 200);
        c.textList("comorbidities", comorbidities, 200);
        c.textList("continuous_medications", continuousMedications, 200);
        c.maxLength("notes", notes, Checks.MAX_TEXT);
        return c.errors();
    }
}
