package br.univates.medicalfield.clinical.sync.strategy;

import java.util.List;

/** As estratégias disponíveis e a escolha pela configuração. Nova estratégia: acrescentar em ALL. */
public final class ConflictStrategies {

    public static final List<ConflictResolutionStrategy> ALL =
            List.of(new LastWriteWinsStrategy(), new ServerWinsStrategy());

    private ConflictStrategies() {
    }

    /** Nome desconhecido derruba a subida do serviço: melhor que resolver conflitos com a regra errada. */
    public static ConflictResolutionStrategy select(List<ConflictResolutionStrategy> available, String name) {
        String wanted = name == null ? "" : name.strip();
        return available.stream()
                .filter(s -> s.name().equals(wanted))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unknown sync strategy '" + wanted + "'. Available: "
                        + available.stream().map(ConflictResolutionStrategy::name).toList()));
    }
}
