package br.univates.medicalfield.clinical.sync;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.NewMedicalRecord;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;
import br.univates.medicalfield.clinical.sync.strategy.ConflictResolutionStrategy;

/** Comandos de prontuário. O payload tem o formato do POST /prontuario; a pessoa do prontuário não muda. */
@Component
class MedicalRecordSync extends MutableEntitySync<NewMedicalRecord, MedicalRecord> {

    private final MedicalRecordRepository records;
    private final PatientRepository patients;
    private final PayloadReader reader;

    MedicalRecordSync(MedicalRecordRepository records, PatientRepository patients, SyncRepository sync,
            ConflictResolutionStrategy strategy, PayloadReader reader) {
        super(sync, strategy);
        this.records = records;
        this.patients = patients;
        this.reader = reader;
    }

    @Override
    public String entity() {
        return "medical_record";
    }

    @Override
    public int rank() {
        return 1;
    }

    @Override
    protected NewMedicalRecord read(PushItem item, Context ctx) {
        NewMedicalRecord r = reader.read(item.payload(), NewMedicalRecord.class);
        PayloadReader.requireSameId(r.id(), item.entityId());
        PayloadReader.requireValid(r.validate());
        return r;
    }

    @Override
    protected Optional<Integer> findVersion(UUID id) {
        return records.findVersion(id);
    }

    @Override
    protected Optional<MedicalRecord> lockCurrent(UUID id) {
        return records.findByIdForUpdate(id);
    }

    @Override
    protected void checkCreate(NewMedicalRecord r) {
        if (!patients.exists(r.patientId())) {
            throw ItemFailure.missingDependency("patient not found: " + r.patientId());
        }
        if (records.existsForPatient(r.patientId())) {
            throw ItemFailure.rejected("patient already has a medical record");
        }
    }

    @Override
    protected void checkUpdate(NewMedicalRecord r, MedicalRecord current) {
        if (!current.patientId().equals(r.patientId())) {
            throw ItemFailure.rejected("patient_id: cannot change");
        }
    }

    @Override
    protected void insert(UUID id, NewMedicalRecord r, Stamp s) {
        records.insert(new MedicalRecord(id, r.patientId(), r.bloodType(), r.allergies(), r.comorbidities(),
                r.continuousMedications(), r.notes(), 1, s.modifiedAt(), s.professionalId(), s.now(),
                s.professionalId(), null), s.clientModifiedAt());
    }

    @Override
    protected void update(MedicalRecord current, NewMedicalRecord r, int newVersion, Stamp s) {
        records.update(new MedicalRecord(current.id(), current.patientId(), r.bloodType(), r.allergies(),
                r.comorbidities(), r.continuousMedications(), r.notes(), newVersion, s.modifiedAt(),
                s.professionalId(), current.createdAt(), current.createdBy(), null), s.clientModifiedAt());
    }
}
