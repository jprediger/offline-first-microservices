package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.List;

import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.Medication;
import br.univates.medicalfield.clinical.domain.Patient;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Resposta do GET /sync/pull.
 *
 * @param cursor horário do servidor: o client manda de volta como ?since= no próximo pull
 *               (nunca o relógio do dispositivo)
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PullResponse(
        OffsetDateTime cursor,
        List<Medication> medications,
        List<Patient> patients,
        List<MedicalRecord> medicalRecords) {
}
