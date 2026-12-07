package br.univates.medicalfield.clinical.sync.strategy;

/**
 * Strategy (GoF): a regra que decide quem vence quando o mesmo registro mudou no
 * servidor e no client. Só é chamada quando há conflito de fato, isto é, quando a
 * base_version enviada pelo client já não é a versão atual do servidor.
 * A estratégia ativa vem da configuração (SYNC_STRATEGY).
 */
public interface ConflictResolutionStrategy {

    /** Nome usado na configuração e gravado em clinical.sync_conflict.strategy. */
    String name();

    Outcome resolve(Syncable server, Syncable client);
}
