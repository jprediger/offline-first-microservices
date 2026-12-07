package br.univates.medicalfield.clinical.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.domain.NewPatient;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.PatientService;

@RestController
public class PatientController {

    private final PatientService patients;

    public PatientController(PatientService patients) {
        this.patients = patients;
    }

    @PostMapping("/pessoa")
    @ResponseStatus(HttpStatus.CREATED)
    public Patient create(@RequestBody NewPatient body,
            @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return patients.create(body, professional.registration());
    }
}
