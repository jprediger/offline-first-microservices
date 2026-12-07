package br.univates.medicalfield.clinical.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.univates.medicalfield.clinical.domain.Assessment;
import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.MedicationAdministration;
import br.univates.medicalfield.clinical.domain.NewAssessment;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.domain.NewMedicationAdministration;
import br.univates.medicalfield.clinical.error.ConflictException;
import br.univates.medicalfield.clinical.error.NotFoundException;
import br.univates.medicalfield.clinical.error.UnprocessableException;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.MedicationRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;

/**
 * Atendimentos (GET/POST /atendimento). O profissional de todos os registros
 * (atendimento, avaliações, medicações) é o do token, nunca o do corpo.
 */
@Service
public class EncounterService {

    private final EncounterRepository encounters;
    private final PatientRepository patients;
    private final MedicationRepository medications;
    private final Clock clock;

    public EncounterService(EncounterRepository encounters, PatientRepository patients,
            MedicationRepository medications, Clock clock) {
        this.encounters = encounters;
        this.patients = patients;
        this.medications = medications;
        this.clock = clock;
    }

    public List<Encounter> listAll() {
        return encounters.findAll();
    }

    /** Atendimentos de uma pessoa: GET /atendimento/{id} recebe o id da pessoa. */
    public List<Encounter> listByPatient(UUID patientId) {
        if (!patients.exists(patientId)) {
            throw new NotFoundException("patient not found");
        }
        return encounters.findByPatientId(patientId);
    }

    @Transactional
    public Encounter create(NewEncounter req, String professionalId) {
        List<String> errors = req.validate();
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        if (!patients.exists(req.patientId())) {
            throw new UnprocessableException("patient not found: " + req.patientId());
        }
        checkCorrection(req);
        checkMedications(req);

        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        if (req.id() != null && encounters.exists(id)) {
            throw new ConflictException("encounter already exists");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime recordedAt = req.recordedAt() != null ? req.recordedAt() : now;

        List<Assessment> assessments = req.assessments().stream()
                .map(a -> toAssessment(a, id, professionalId, recordedAt)).toList();
        List<MedicationAdministration> administrations = req.medicationAdministrations().stream()
                .map(m -> toAdministration(m, id, professionalId, recordedAt)).toList();

        encounters.insert(new Encounter(id, req.patientId(), null, professionalId, req.startedAt(), req.location(),
                req.latitude(), req.longitude(), req.chiefComplaint(), req.triageProtocol(), req.triageColor(),
                req.destination(), req.notes(), req.correctsId(), recordedAt, now, assessments, administrations));
        return encounters.findById(id).orElseThrow();
    }

    /** Uma correção aponta para um atendimento existente da mesma pessoa. */
    private void checkCorrection(NewEncounter req) {
        if (req.correctsId() == null) {
            return;
        }
        UUID patientOfCorrected = encounters.findPatientId(req.correctsId())
                .orElseThrow(() -> new UnprocessableException("corrects_id: encounter not found"));
        if (!patientOfCorrected.equals(req.patientId())) {
            throw new UnprocessableException("corrects_id: must point to an encounter of the same patient");
        }
    }

    private void checkMedications(NewEncounter req) {
        Set<UUID> wanted = new LinkedHashSet<>();
        req.medicationAdministrations().stream().map(NewMedicationAdministration::medicationId)
                .filter(Objects::nonNull).forEach(wanted::add);
        Set<UUID> missing = new LinkedHashSet<>(wanted);
        missing.removeAll(medications.findExistingIds(wanted));
        if (!missing.isEmpty()) {
            throw new UnprocessableException("medication not found: " + missing);
        }
    }

    private static Assessment toAssessment(NewAssessment a, UUID encounterId, String professionalId,
            OffsetDateTime recordedAt) {
        return new Assessment(a.id() != null ? a.id() : UUID.randomUUID(), encounterId, professionalId,
                a.measuredAt(), a.systolicBp(), a.diastolicBp(), a.heartRate(), a.respiratoryRate(), a.spo2(),
                a.temperature(), a.bloodGlucose(), a.painScore(), a.glasgowEye(), a.glasgowVerbal(),
                a.glasgowMotor(), a.glasgowTotal(), a.notes(), recordedAt);
    }

    private static MedicationAdministration toAdministration(NewMedicationAdministration m, UUID encounterId,
            String professionalId, OffsetDateTime recordedAt) {
        return new MedicationAdministration(m.id() != null ? m.id() : UUID.randomUUID(), encounterId,
                m.medicationId(), null, professionalId, m.administeredAt(), m.dose(), m.doseUnit(), m.route(),
                m.notes(), recordedAt);
    }
}
