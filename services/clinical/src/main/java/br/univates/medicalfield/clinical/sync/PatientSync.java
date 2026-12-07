package br.univates.medicalfield.clinical.sync;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import br.univates.medicalfield.clinical.domain.NewPatient;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.repository.PatientRepository;
import br.univates.medicalfield.clinical.sync.strategy.ConflictResolutionStrategy;

/** Comandos de pessoa. O payload tem o formato do POST /pessoa; update substitui os campos editáveis. */
@Component
class PatientSync extends MutableEntitySync<NewPatient, Patient> {

    private final PatientRepository patients;
    private final PayloadReader reader;

    PatientSync(PatientRepository patients, SyncRepository sync, ConflictResolutionStrategy strategy,
            PayloadReader reader) {
        super(sync, strategy);
        this.patients = patients;
        this.reader = reader;
    }

    @Override
    public String entity() {
        return "patient";
    }

    @Override
    public int rank() {
        return 0;
    }

    @Override
    protected NewPatient read(PushItem item, Context ctx) {
        NewPatient p = reader.read(item.payload(), NewPatient.class);
        PayloadReader.requireSameId(p.id(), item.entityId());
        PayloadReader.requireValid(p.validate(ctx.now().toLocalDate()));
        return p;
    }

    @Override
    protected Optional<Integer> findVersion(UUID id) {
        return patients.findVersion(id);
    }

    @Override
    protected Optional<Patient> lockCurrent(UUID id) {
        return patients.findByIdForUpdate(id);
    }

    @Override
    protected void checkCreate(NewPatient payload) {
        // pessoa não depende de nada
    }

    @Override
    protected void insert(UUID id, NewPatient p, Stamp s) {
        patients.insert(new Patient(id, p.name(), p.birthDate(), p.estimatedAge(), p.sex(), p.cpf(), p.cns(),
                p.phone(), p.email(), p.emergencyContactName(), p.emergencyContactPhone(), 1, s.modifiedAt(),
                s.professionalId(), s.now(), s.professionalId()), s.clientModifiedAt());
    }

    @Override
    protected void update(Patient current, NewPatient p, int newVersion, Stamp s) {
        patients.update(new Patient(current.id(), p.name(), p.birthDate(), p.estimatedAge(), p.sex(), p.cpf(), p.cns(),
                p.phone(), p.email(), p.emergencyContactName(), p.emergencyContactPhone(), newVersion, s.modifiedAt(),
                s.professionalId(), current.createdAt(), current.createdBy()), s.clientModifiedAt());
    }
}
