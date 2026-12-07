package br.univates.medicalfield.clinical.sync.strategy;

/** O que já está no servidor nunca é sobrescrito por uma alteração feita sobre uma versão antiga. */
public final class ServerWinsStrategy implements ConflictResolutionStrategy {

    public static final String NAME = "server-wins";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Outcome resolve(Syncable server, Syncable client) {
        return Outcome.SERVER_KEPT;
    }
}
