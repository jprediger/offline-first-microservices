package br.univates.medicalfield.clinical.sync.strategy;

import java.util.Comparator;

/**
 * Vence a alteração mais recente (padrão). O horário do client já chega corrigido
 * pelo desvio de relógio do dispositivo. Empate no instante: vence o maior registro
 * de profissional, para o resultado não depender da ordem de chegada; empate total
 * mantém o servidor.
 */
public final class LastWriteWinsStrategy implements ConflictResolutionStrategy {

    public static final String NAME = "last-write-wins";

    private static final Comparator<Syncable> NEWEST = Comparator
            .comparing((Syncable s) -> s.modifiedAt().toInstant())
            .thenComparing(Syncable::modifiedBy, Comparator.nullsFirst(Comparator.naturalOrder()));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Outcome resolve(Syncable server, Syncable client) {
        return NEWEST.compare(client, server) > 0 ? Outcome.CLIENT_APPLIED : Outcome.SERVER_KEPT;
    }
}
