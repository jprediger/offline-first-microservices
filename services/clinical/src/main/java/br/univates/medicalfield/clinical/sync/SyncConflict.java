package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Uma linha de clinical.sync_conflict: a prova de que a estratégia agiu. */
public record SyncConflict(
        UUID commandId,
        String entity,
        UUID entityId,
        String strategy,
        String outcome,
        int serverVersion,
        int clientBaseVersion,
        OffsetDateTime serverModifiedAt,
        OffsetDateTime clientModifiedAt,
        long clockSkewMs,
        String professionalId) {
}
