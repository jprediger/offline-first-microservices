package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Um comando da fila outbox do client.
 *
 * @param commandId   chave de idempotência (clinical.processed_command)
 * @param operation   create ou update (update só em patient e medical_record)
 * @param entity      patient, medical_record ou encounter
 * @param entityId    UUID do registro, gerado no client
 * @param baseVersion versão do servidor que o client conhecia (obrigatória em update)
 * @param modifiedAt  horário da alteração no relógio do dispositivo
 * @param payload     snapshot do registro, no formato do POST /pessoa, /prontuario ou /atendimento
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PushItem(
        UUID commandId,
        String operation,
        String entity,
        UUID entityId,
        Integer baseVersion,
        OffsetDateTime modifiedAt,
        JsonNode payload) {
}
