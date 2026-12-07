package br.univates.medicalfield.clinical.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import br.univates.medicalfield.clinical.sync.strategy.Syncable;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** Prontuário (clinical.medical_record), um por pessoa. patient vem do JOIN nas leituras. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record MedicalRecord(
        UUID id,
        UUID patientId,
        String bloodType,
        List<String> allergies,
        List<String> comorbidities,
        List<String> continuousMedications,
        String notes,
        int version,
        OffsetDateTime modifiedAt,
        String modifiedBy,
        OffsetDateTime createdAt,
        String createdBy,
        PatientSummary patient) implements Syncable {
}
