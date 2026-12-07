package br.univates.medicalfield.clinical.sync;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * Converte o payload de um item no corpo correspondente das rotas REST (NewPatient,
 * NewMedicalRecord, NewEncounter), para o sync usar a mesma validação. Campos a mais
 * (version, modified_at... do snapshot do client) são ignorados.
 */
@Component
class PayloadReader {

    private final JsonMapper mapper;

    PayloadReader(JsonMapper mapper) {
        this.mapper = mapper;
    }

    <T> T read(JsonNode payload, Class<T> type) {
        if (payload == null || !payload.isObject()) {
            throw ItemFailure.rejected("payload: must be a JSON object");
        }
        ObjectReader reader = mapper.readerFor(type).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        try {
            return reader.readValue(payload);
        } catch (JacksonException e) {
            throw ItemFailure.rejected("payload: invalid value or type" + field(e));
        }
    }

    /** O id do payload, se vier, tem que ser o entity_id do item. */
    static void requireSameId(UUID payloadId, UUID entityId) {
        if (payloadId != null && !payloadId.equals(entityId)) {
            throw ItemFailure.rejected("payload.id: must match entity_id");
        }
    }

    static void requireValid(List<String> errors) {
        if (!errors.isEmpty()) {
            throw ItemFailure.rejected("invalid payload: " + String.join("; ", errors));
        }
    }

    /** Só o caminho do campo: a mensagem do Jackson pode citar classes internas. */
    private static String field(JacksonException e) {
        String path = e.getPathReference();
        return path == null || path.isBlank() ? "" : " at " + path.replaceAll(".*\\[\"", "").replaceAll("\"\\]$", "");
    }
}
