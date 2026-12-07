package br.univates.medicalfield.clinical.sync;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Desfecho de cada item do push. O client tira o comando da fila em APPLIED,
 * DUPLICATE e CONFLICT_RESOLVED; tenta de novo em MISSING_DEPENDENCY; marca como
 * falho em REJECTED (não trava a fila).
 */
public enum PushStatus {
    /** Gravado agora. */
    APPLIED,
    /** Já processado antes (mesmo command_id) ou registro imutável já existente: nada foi gravado. */
    DUPLICATE,
    /** Versão desatualizada: a estratégia decidiu (ver outcome). */
    CONFLICT_RESOLVED,
    /** Falta o registro pai (pessoa, atendimento corrigido) ou o próprio registro, no caso de update. */
    MISSING_DEPENDENCY,
    /** Inválido; reenviar igual não adianta. */
    REJECTED;

    @JsonValue
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    boolean marksCommandProcessed() {
        return this == APPLIED || this == CONFLICT_RESOLVED;
    }
}
