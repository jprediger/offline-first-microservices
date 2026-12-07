package br.univates.medicalfield.clinical.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.domain.Medication;
import br.univates.medicalfield.clinical.repository.MedicationRepository;

@RestController
public class MedicationController {

    private final MedicationRepository medications;

    public MedicationController(MedicationRepository medications) {
        this.medications = medications;
    }

    /** Medicamentos ativos, em ordem alfabética. */
    @GetMapping("/medicamento")
    public List<Medication> list() {
        return medications.findAllActive();
    }
}
