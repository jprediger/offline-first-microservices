package br.univates.medicalfield.clinical.sync;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.MedicationRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;

/**
 * Sync do client offline. É o Context da Strategy: os conflitos de patient e
 * medical_record são resolvidos pela estratégia configurada (via PatientSync e
 * MedicalRecordSync).
 *
 * <p>Push: cada item roda na própria transação, junto com o INSERT do command_id em
 * clinical.processed_command (Idempotent Receiver). Um item ruim não desfaz os
 * outros, e reenviar o lote não duplica nada. Os itens são aplicados na ordem de
 * dependência (pessoa → prontuário → atendimento) e respondidos na ordem do pedido.
 */
@Service
public class SyncService {

    /**
     * O pull volta um pouco antes do cursor: uma gravação que começou antes do pull
     * anterior (server_updated_at = início da transação) e só confirmou depois não se
     * perde. O client recebe alguns registros repetidos e faz upsert por id.
     */
    static final Duration PULL_OVERLAP = Duration.ofSeconds(5);

    private static final Logger log = LoggerFactory.getLogger(SyncService.class);
    private static final List<String> OPERATIONS = List.of("create", "update");

    private final Map<String, EntitySync> handlers;
    private final SyncRepository sync;
    private final PatientRepository patients;
    private final MedicalRecordRepository records;
    private final MedicationRepository medications;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SyncService(List<EntitySync> handlers, SyncRepository sync, PatientRepository patients,
            MedicalRecordRepository records, MedicationRepository medications, TransactionTemplate tx, Clock clock) {
        this.handlers = handlers.stream().collect(Collectors.toUnmodifiableMap(EntitySync::entity, Function.identity()));
        this.sync = sync;
        this.patients = patients;
        this.records = records;
        this.medications = medications;
        this.tx = tx;
        this.clock = clock;
    }

    public PushResponse push(PushRequest request, String professionalId) {
        List<String> errors = request.validate();
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        EntitySync.Context ctx = new EntitySync.Context(professionalId,
                ClockSkew.between(request.sentAt(), OffsetDateTime.now(clock)));

        List<PushItem> items = request.items();
        PushResult[] results = new PushResult[items.size()];
        IntStream.range(0, items.size()).boxed()
                .sorted(Comparator.comparingInt(i -> rank(items.get(i)))) // estável: mantém a ordem do client
                .forEach(i -> results[i] = process(items.get(i), ctx));
        return new PushResponse(Arrays.asList(results));
    }

    /**
     * Dados de apoio alterados desde o cursor (ou todos, sem cursor). O novo cursor é o
     * now() do banco, a mesma régua do server_updated_at, e nunca o relógio do client.
     */
    @Transactional(readOnly = true)
    public PullResponse pull(OffsetDateTime since) {
        OffsetDateTime cursor = sync.databaseNow();
        OffsetDateTime from = since == null ? null : since.minus(PULL_OVERLAP);
        return new PullResponse(cursor, medications.findChangedSince(from), patients.findChangedSince(from),
                records.findChangedSince(from));
    }

    private int rank(PushItem item) {
        EntitySync handler = item.entity() == null ? null : handlers.get(item.entity());
        return handler == null ? Integer.MAX_VALUE : handler.rank();
    }

    private PushResult process(PushItem item, EntitySync.Context ctx) {
        String problem = structuralProblem(item);
        if (problem != null) {
            return failure(item, PushStatus.REJECTED, problem);
        }
        EntitySync handler = handlers.get(item.entity());
        try {
            return tx.execute(status -> apply(handler, item, ctx));
        } catch (ItemFailure f) {
            return failure(item, f.status(), f.getMessage());
        } catch (DuplicateKeyException e) {
            // Outro push confirmou o mesmo comando ao mesmo tempo, ou o cpf/cns já é de outra pessoa.
            if (sync.isProcessed(item.commandId())) {
                return result(item, EntitySync.Applied.duplicate(handler.currentVersion(item.entityId())));
            }
            return failure(item, PushStatus.REJECTED, "resource already exists (duplicated id, cpf or cns)");
        } catch (DataIntegrityViolationException e) {
            log.warn("item do sync recusado pelo banco: {}", e.getMostSpecificCause().getMessage());
            return failure(item, PushStatus.REJECTED, "data integrity violation");
        }
    }

    private PushResult apply(EntitySync handler, PushItem item, EntitySync.Context ctx) {
        if (sync.isProcessed(item.commandId())) {
            return result(item, EntitySync.Applied.duplicate(handler.currentVersion(item.entityId())));
        }
        EntitySync.Applied applied = "create".equals(item.operation())
                ? handler.create(item, ctx)
                : handler.update(item, ctx);
        if (applied.status().marksCommandProcessed()) {
            sync.markProcessed(item.commandId(), item.entity(), item.entityId(), item.operation(),
                    applied.processedOutcome(), ctx.professionalId());
        }
        if (applied.conflict() != null) {
            log.info("conflito de sync em {} {}: {}", item.entity(), item.entityId(), applied.processedOutcome());
        }
        return result(item, applied);
    }

    private String structuralProblem(PushItem item) {
        if (item.entity() == null || !handlers.containsKey(item.entity())) {
            return "entity: must be one of " + handlers.values().stream()
                    .sorted(Comparator.comparingInt(EntitySync::rank)).map(EntitySync::entity).toList();
        }
        if (!OPERATIONS.contains(item.operation())) {
            return "operation: must be one of " + OPERATIONS;
        }
        if (item.entityId() == null) {
            return "entity_id: is required";
        }
        return null;
    }

    private static PushResult result(PushItem item, EntitySync.Applied applied) {
        return new PushResult(item.commandId(), item.entity(), item.entityId(), applied.status(),
                applied.conflict() == null ? null : applied.conflict().value(), applied.serverVersion(), null);
    }

    private static PushResult failure(PushItem item, PushStatus status, String message) {
        return new PushResult(item.commandId(), item.entity(), item.entityId(), status, null, null, message);
    }
}
