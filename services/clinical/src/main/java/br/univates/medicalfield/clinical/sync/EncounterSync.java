package br.univates.medicalfield.clinical.sync;

import java.util.UUID;

import org.springframework.stereotype.Component;

import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.error.ConflictException;
import br.univates.medicalfield.clinical.error.UnprocessableException;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;
import br.univates.medicalfield.clinical.service.EncounterService;

/**
 * Comandos de atendimento (com avaliações e medicações no mesmo payload, como no
 * POST /atendimento). Só create: o atendimento é imutável, e uma correção é um
 * atendimento novo com corrects_id. Por isso nunca há conflito aqui.
 */
@Component
class EncounterSync implements EntitySync {

    private final EncounterRepository encounters;
    private final PatientRepository patients;
    private final EncounterService encounterService;
    private final PayloadReader reader;

    EncounterSync(EncounterRepository encounters, PatientRepository patients, EncounterService encounterService,
            PayloadReader reader) {
        this.encounters = encounters;
        this.patients = patients;
        this.encounterService = encounterService;
        this.reader = reader;
    }

    @Override
    public String entity() {
        return "encounter";
    }

    @Override
    public int rank() {
        return 2;
    }

    @Override
    public Integer currentVersion(UUID id) {
        return null;
    }

    @Override
    public Applied create(PushItem item, Context ctx) {
        NewEncounter req = reader.read(item.payload(), NewEncounter.class);
        PayloadReader.requireSameId(req.id(), item.entityId());
        PayloadReader.requireValid(req.validate());
        if (encounters.exists(item.entityId())) {
            return Applied.duplicate(null);
        }
        if (!patients.exists(req.patientId())) {
            throw ItemFailure.missingDependency("patient not found: " + req.patientId());
        }
        if (req.correctsId() != null && !encounters.exists(req.correctsId())) {
            throw ItemFailure.missingDependency("corrects_id: encounter not found: " + req.correctsId());
        }
        // recorded_at é a hora do registro no dispositivo: sem ela no payload, vale a do comando.
        NewEncounter withId = new NewEncounter(item.entityId(), req.patientId(), req.startedAt(), req.location(),
                req.latitude(), req.longitude(), req.chiefComplaint(), req.triageProtocol(), req.triageColor(),
                req.destination(), req.notes(), req.correctsId(),
                req.recordedAt() != null ? req.recordedAt() : item.modifiedAt(),
                req.assessments(), req.medicationAdministrations());
        try {
            encounterService.create(withId, ctx.professionalId());
        } catch (ValidationException e) {
            throw ItemFailure.rejected("invalid payload: " + String.join("; ", e.details()));
        } catch (ConflictException e) {
            return Applied.duplicate(null);
        } catch (UnprocessableException e) {
            throw ItemFailure.rejected(e.getMessage());
        }
        return Applied.applied(null);
    }

    @Override
    public Applied update(PushItem item, Context ctx) {
        throw ItemFailure.rejected("encounter is immutable: send a new encounter with corrects_id");
    }
}
