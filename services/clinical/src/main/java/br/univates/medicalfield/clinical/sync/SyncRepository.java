package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Controle do sync: clinical.processed_command (Idempotent Receiver) e clinical.sync_conflict. */
@Repository
public class SyncRepository {

    private final JdbcClient jdbc;

    public SyncRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isProcessed(UUID commandId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.processed_command WHERE command_id = ?)")
                .param(commandId).query(Boolean.class).single();
    }

    /**
     * Na mesma transação que aplica o item. Dois pushes simultâneos do mesmo comando:
     * o segundo esbarra na PK e é desfeito por inteiro.
     */
    public void markProcessed(UUID commandId, String entity, UUID entityId, String operation, String outcome,
            String professionalId) {
        jdbc.sql("""
                INSERT INTO clinical.processed_command (command_id, entity, entity_id, operation, outcome, professional_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .params(commandId, entity, entityId, operation, outcome, professionalId)
                .update();
    }

    public void recordConflict(SyncConflict c) {
        jdbc.sql("""
                INSERT INTO clinical.sync_conflict
                    (command_id, entity, entity_id, strategy, outcome, server_version, client_base_version,
                     server_modified_at, client_modified_at, clock_skew_ms, professional_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(c.commandId(), c.entity(), c.entityId(), c.strategy(), c.outcome(), c.serverVersion(),
                        c.clientBaseVersion(), c.serverModifiedAt(), c.clientModifiedAt(), c.clockSkewMs(),
                        c.professionalId())
                .update();
    }

    /** now() do banco: a mesma régua do server_updated_at, usada como cursor do pull. */
    public OffsetDateTime databaseNow() {
        return jdbc.sql("SELECT now()").query(OffsetDateTime.class).single();
    }
}
