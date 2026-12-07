package br.univates.medicalfield.clinical.sync.strategy;

import java.time.OffsetDateTime;

/**
 * Registro que pode entrar em conflito no sync: só Patient e MedicalRecord (o
 * atendimento e os filhos são imutáveis). É o que a estratégia compara.
 */
public interface Syncable {

    /** Versão controlada pelo servidor, +1 a cada gravação. */
    int version();

    /** Horário da modificação; no lado do client, já corrigido pelo desvio de relógio do lote. */
    OffsetDateTime modifiedAt();

    /** Registro do profissional que fez a modificação (desempate determinístico). */
    String modifiedBy();
}
