package br.univates.medicalfield.clinical.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.domain.Medication;
import br.univates.medicalfield.clinical.repository.MedicationRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "medicamento", description = "Catálogo de medicamentos usado nos atendimentos.")
public class MedicationController {

    private final MedicationRepository medications;

    public MedicationController(MedicationRepository medications) {
        this.medications = medications;
    }

    /** Medicamentos ativos, em ordem alfabética. */
    @Operation(summary = "Lista os medicamentos ativos", description = "Em ordem alfabética.")
    @GetMapping("/medicamento")
    public List<Medication> list() {
        return medications.findAllActive();
    }
}
