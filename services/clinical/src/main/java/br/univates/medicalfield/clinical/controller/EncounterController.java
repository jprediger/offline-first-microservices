package br.univates.medicalfield.clinical.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.EncounterService;

@RestController
public class EncounterController {

    private final EncounterService encounters;

    public EncounterController(EncounterService encounters) {
        this.encounters = encounters;
    }

    /** Todos os atendimentos, do mais recente ao mais antigo (listagem do portal). */
    @GetMapping("/atendimento")
    public List<Encounter> listAll() {
        return encounters.listAll();
    }

    /** {id} é o id da pessoa: lista os atendimentos dela. */
    @GetMapping("/atendimento/{id}")
    public List<Encounter> listByPatient(@PathVariable("id") UUID patientId) {
        return encounters.listByPatient(patientId);
    }

    @PostMapping("/atendimento")
    @ResponseStatus(HttpStatus.CREATED)
    public Encounter create(@RequestBody NewEncounter body,
            @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return encounters.create(body, professional.registration());
    }
}
