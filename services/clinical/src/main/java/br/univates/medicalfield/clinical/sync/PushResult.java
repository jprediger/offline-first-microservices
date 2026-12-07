package br.univates.medicalfield.clinical.sync;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Resposta de um item do push, na ordem em que os itens foram enviados.
 *
 * @param outcome       só em CONFLICT_RESOLVED: client_applied ou server_kept
 * @param serverVersion versão atual do registro no servidor (patient e medical_record)
 * @param message       motivo, em REJECTED e MISSING_DEPENDENCY
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PushResult(
        UUID commandId,
        String entity,
        UUID entityId,
        PushStatus status,
        String outcome,
        Integer serverVersion,
        String message) {
}
