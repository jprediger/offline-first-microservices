package br.univates.medicalfield.clinical.sync.strategy;

import java.util.Locale;

/** Desfecho de um conflito: a alteração do client vale, ou o servidor fica como está. */
public enum Outcome {
    CLIENT_APPLIED,
    SERVER_KEPT;

    /** Valor gravado em clinical.sync_conflict.outcome e devolvido no push. */
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }
}
