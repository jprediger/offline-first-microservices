package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import br.univates.medicalfield.clinical.sync.strategy.ConflictResolutionStrategy;
import br.univates.medicalfield.clinical.sync.strategy.Outcome;
import br.univates.medicalfield.clinical.sync.strategy.Syncable;

/**
 * Fluxo comum de patient e medical_record, as entidades que podem ter conflito:
 * <ul>
 *   <li>create: upsert por UUID; se o registro já existe, DUPLICATE sem gravar;</li>
 *   <li>update com base_version igual à versão atual: aplica, versão + 1;</li>
 *   <li>update com base_version antiga: a estratégia decide, e o conflito é registrado.</li>
 * </ul>
 *
 * @param <P> corpo do payload (NewPatient, NewMedicalRecord)
 * @param <T> registro gravado (Patient, MedicalRecord)
 */
abstract class MutableEntitySync<P, T extends Syncable> implements EntitySync {

    /** Horários e autor de uma gravação vinda do sync. */
    record Stamp(OffsetDateTime modifiedAt, OffsetDateTime clientModifiedAt, String professionalId,
            OffsetDateTime now) {
    }

    /** O lado do client na comparação da estratégia. */
    private record ClientChange(int version, OffsetDateTime modifiedAt, String modifiedBy) implements Syncable {
    }

    private final SyncRepository sync;
    private final ConflictResolutionStrategy strategy;

    MutableEntitySync(SyncRepository sync, ConflictResolutionStrategy strategy) {
        this.sync = sync;
        this.strategy = strategy;
    }

    /** Lê e valida o payload (REJECTED se inválido). */
    protected abstract P read(PushItem item, Context ctx);

    protected abstract Optional<Integer> findVersion(UUID id);

    protected abstract Optional<T> lockCurrent(UUID id);

    /** Dependências da criação (MISSING_DEPENDENCY ou REJECTED). */
    protected abstract void checkCreate(P payload);

    /** Regras extras do update, ex.: campos que não mudam. */
    protected void checkUpdate(P payload, T current) {
    }

    protected abstract void insert(UUID id, P payload, Stamp stamp);

    protected abstract void update(T current, P payload, int newVersion, Stamp stamp);

    @Override
    public Integer currentVersion(UUID id) {
        return findVersion(id).orElse(null);
    }

    @Override
    public Applied create(PushItem item, Context ctx) {
        P payload = read(item, ctx);
        Optional<Integer> existing = findVersion(item.entityId());
        if (existing.isPresent()) {
            return Applied.duplicate(existing.get());
        }
        checkCreate(payload);
        insert(item.entityId(), payload, stamp(item, ctx));
        return Applied.applied(1);
    }

    @Override
    public Applied update(PushItem item, Context ctx) {
        Integer base = item.baseVersion();
        if (base == null) {
            throw ItemFailure.rejected("base_version: is required for update");
        }
        P payload = read(item, ctx);
        T current = lockCurrent(item.entityId())
                .orElseThrow(() -> ItemFailure.missingDependency(entity() + " not found: " + item.entityId()));
        checkUpdate(payload, current);
        if (base > current.version()) {
            throw ItemFailure.rejected("base_version: ahead of server version " + current.version());
        }

        Stamp stamp = stamp(item, ctx);
        int next = current.version() + 1;
        if (base == current.version()) {
            update(current, payload, next, stamp);
            return Applied.applied(next);
        }

        Outcome outcome = strategy.resolve(current, new ClientChange(base, stamp.modifiedAt(), stamp.professionalId()));
        sync.recordConflict(new SyncConflict(item.commandId(),entity(), item.entityId(), strategy.name(),
                outcome.value(), current.version(), base, current.modifiedAt(), stamp.modifiedAt(),
                ctx.skew().offsetMillis(), ctx.professionalId()));
        if (outcome == Outcome.CLIENT_APPLIED) {
            update(current, payload, next, stamp);
            return new Applied(PushStatus.CONFLICT_RESOLVED, outcome, next);
        }
        return new Applied(PushStatus.CONFLICT_RESOLVED, outcome, current.version());
    }

    private static Stamp stamp(PushItem item, Context ctx) {
        return new Stamp(ctx.skew().correct(item.modifiedAt()), item.modifiedAt(), ctx.professionalId(), ctx.now());
    }
}
