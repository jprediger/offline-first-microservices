package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Corpo do POST /sync/push.
 *
 * @param sentAt relógio do dispositivo na hora do envio: base da correção do desvio
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PushRequest(OffsetDateTime sentAt, List<PushItem> items) {

    public static final int MAX_ITEMS = 500;

    public PushRequest {
        items = items == null ? List.of() : items;
    }

    /**
     * Erros do lote inteiro (400). Problemas de um item só viram REJECTED nesse item,
     * para não travar a fila; o command_id é exigido porque é com ele que o client
     * associa a resposta ao comando.
     */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (sentAt == null) {
            errors.add("sent_at: is required");
        }
        if (items.size() > MAX_ITEMS) {
            errors.add("items: must have at most " + MAX_ITEMS + " items");
            return errors;
        }
        for (int i = 0; i < items.size(); i++) {
            PushItem item = items.get(i);
            if (item == null) {
                errors.add("items[" + i + "]: must not be null");
            } else if (item.commandId() == null) {
                errors.add("items[" + i + "].command_id: is required");
            }
        }
        return errors;
    }
}
