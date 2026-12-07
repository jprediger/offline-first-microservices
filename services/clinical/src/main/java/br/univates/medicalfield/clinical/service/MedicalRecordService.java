package br.univates.medicalfield.clinical.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.NewMedicalRecord;
import br.univates.medicalfield.clinical.error.ConflictException;
import br.univates.medicalfield.clinical.error.NotFoundException;
import br.univates.medicalfield.clinical.error.UnprocessableException;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;

/** Prontuários (GET/POST /prontuario). */
@Service
public class MedicalRecordService {

    private final MedicalRecordRepository records;
    private final PatientRepository patients;
    private final Clock clock;

    public MedicalRecordService(MedicalRecordRepository records, PatientRepository patients, Clock clock) {
        this.records = records;
        this.patients = patients;
        this.clock = clock;
    }

    public List<MedicalRecord> list() {
        return records.findAll();
    }

    /** O prontuário da pessoa: GET /prontuario/{id} recebe o id da pessoa. */
    public MedicalRecord getByPatient(UUID patientId) {
        return records.findByPatientId(patientId)
                .orElseThrow(() -> new NotFoundException("medical record not found"));
    }

    @Transactional
    public MedicalRecord create(NewMedicalRecord req, String professionalId) {
        List<String> errors = req.validate();
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        // 409 só para o mesmo id (reenvio do client offline, que o trata como concluído).
        // Outro prontuário para a mesma pessoa é 422: este não foi criado, e o client precisa saber.
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        if (req.id() != null && records.exists(id)) {
            throw new ConflictException("medical record already exists");
        }
        if (!patients.exists(req.patientId())) {
            throw new UnprocessableException("patient not found: " + req.patientId());
        }
        if (records.existsForPatient(req.patientId())) {
            throw new UnprocessableException("patient already has a medical record");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        records.insert(new MedicalRecord(id, req.patientId(), req.bloodType(), req.allergies(), req.comorbidities(),
                req.continuousMedications(), req.notes(), 1, now, professionalId, now, professionalId, null));
        return getByPatient(req.patientId());
    }
}
