package br.univates.medicalfield.clinical.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import br.univates.medicalfield.clinical.sync.strategy.Syncable;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Pessoa atendida (clinical.patient). version, modified_* e created_* são
 * controlados pelo servidor; o client usa version como baseVersion no sync (E5).
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record Patient(
        UUID id,
        String name,
        LocalDate birthDate,
        Integer estimatedAge,
        String sex,
        String cpf,
        String cns,
        String phone,
        String email,
        String emergencyContactName,
        String emergencyContactPhone,
        int version,
        OffsetDateTime modifiedAt,
        String modifiedBy,
        OffsetDateTime createdAt,
        String createdBy) implements Syncable {
}
