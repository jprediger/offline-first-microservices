package br.univates.medicalfield.clinical.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import br.univates.medicalfield.clinical.domain.NewPatient;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.error.ConflictException;
import br.univates.medicalfield.clinical.error.UnprocessableException;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.PatientRepository;

/** Cadastro de pessoas (POST /pessoa). */
@Service
public class PatientService {

    private final PatientRepository patients;
    private final Clock clock;

    public PatientService(PatientRepository patients, Clock clock) {
        this.patients = patients;
        this.clock = clock;
    }

    public Patient create(NewPatient req, String professionalId) {
        List<String> errors = req.validate(LocalDate.now(clock));
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        // 409 só para o mesmo id (reenvio do client offline, que o trata como concluído).
        // CPF/CNS de OUTRA pessoa é 422: esta pessoa não foi criada, e o client precisa saber.
        if (req.id() != null && patients.exists(id)) {
            throw new ConflictException("patient already exists");
        }
        if (req.cpf() != null && patients.existsByCpf(req.cpf())) {
            throw new UnprocessableException("cpf already registered to another patient");
        }
        if (req.cns() != null && patients.existsByCns(req.cns())) {
            throw new UnprocessableException("cns already registered to another patient");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        Patient patient = new Patient(id, req.name(), req.birthDate(), req.estimatedAge(), req.sex(), req.cpf(),
                req.cns(), req.phone(), req.email(), req.emergencyContactName(), req.emergencyContactPhone(),
                1, now, professionalId, now, professionalId);
        patients.insert(patient);
        return patient;
    }
}
