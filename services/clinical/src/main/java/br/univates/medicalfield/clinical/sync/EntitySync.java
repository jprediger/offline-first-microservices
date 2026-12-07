package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.UUID;

import br.univates.medicalfield.clinical.sync.strategy.Outcome;

/** Como aplicar os comandos de uma entidade do sync (patient, medical_record, encounter). */
interface EntitySync {

    /** Nome da entidade no push. */
    String entity();

    /** Posição na ordem de dependência: pais antes dos filhos (pessoa → prontuário → atendimento). */
    int rank();

    Applied create(PushItem item, Context ctx);

    Applied update(PushItem item, Context ctx);

    /** Versão atual no servidor, para a resposta de DUPLICATE; null se não existe ou não tem versão. */
    Integer currentVersion(UUID id);

    /** Dados do lote e do profissional, iguais para todos os itens. */
    record Context(String professionalId, ClockSkew skew) {

        OffsetDateTime now() {
            return skew.serverNow();
        }
    }

    /**
     * Resultado de um item aplicado (ou reconhecido como duplicado).
     *
     * @param conflict desfecho da estratégia, só em CONFLICT_RESOLVED
     */
    record Applied(PushStatus status, Outcome conflict, Integer serverVersion) {

        static Applied applied(Integer serverVersion) {
            return new Applied(PushStatus.APPLIED, null, serverVersion);
        }

        static Applied duplicate(Integer serverVersion) {
            return new Applied(PushStatus.DUPLICATE, null, serverVersion);
        }

        /** Valor de clinical.processed_command.outcome. */
        String processedOutcome() {
            return conflict == null ? "applied" : conflict.value();
        }
    }
}
