package br.univates.medicalfield.clinical.sync;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Desvio do relógio do dispositivo, calculado com o sent_at do lote: offset = agora
 * no servidor − sent_at. Somado ao modified_at de cada item, põe o horário do client
 * na escala do servidor; o resultado nunca passa de agora. Supõe que o desvio ficou
 * constante durante o período offline (docs/padroes-de-projeto.md §3.3).
 */
public record ClockSkew(Duration offset, OffsetDateTime serverNow) {

    public static ClockSkew between(OffsetDateTime sentAt, OffsetDateTime serverNow) {
        return new ClockSkew(Duration.between(sentAt, serverNow), serverNow);
    }

    /** Horário do client na escala do servidor; sem horário do client, vale agora. */
    public OffsetDateTime correct(OffsetDateTime clientTime) {
        if (clientTime == null) {
            return serverNow;
        }
        OffsetDateTime corrected = clientTime.plus(offset).withOffsetSameInstant(serverNow.getOffset());
        return corrected.isAfter(serverNow) ? serverNow : corrected;
    }

    public long offsetMillis() {
        return offset.toMillis();
    }
}
