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

import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.NewMedicalRecord;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.MedicalRecordService;

@RestController
public class MedicalRecordController {

    private final MedicalRecordService records;

    public MedicalRecordController(MedicalRecordService records) {
        this.records = records;
    }

    @GetMapping("/prontuario")
    public List<MedicalRecord> list() {
        return records.list();
    }

    /** {id} é o id da pessoa (um prontuário por pessoa). */
    @GetMapping("/prontuario/{id}")
    public MedicalRecord getByPatient(@PathVariable("id") UUID patientId) {
        return records.getByPatient(patientId);
    }

    @PostMapping("/prontuario")
    @ResponseStatus(HttpStatus.CREATED)
    public MedicalRecord create(@RequestBody NewMedicalRecord body,
            @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return records.create(body, professional.registration());
    }
}
