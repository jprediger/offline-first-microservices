package br.univates.medicalfield.clinical.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.EncounterReport;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.error.NotFoundException;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;

/** Dados da ficha de um atendimento, consumidos pelo document (GET /interno/ficha/{id}). */
@Service
public class EncounterReportService {

    private final EncounterRepository encounters;
    private final PatientRepository patients;
    private final MedicalRecordRepository records;

    public EncounterReportService(EncounterRepository encounters, PatientRepository patients,
            MedicalRecordRepository records) {
        this.encounters = encounters;
        this.patients = patients;
        this.records = records;
    }

    @Transactional(readOnly = true)
    public EncounterReport get(UUID encounterId) {
        Encounter encounter = encounters.findById(encounterId)
                .orElseThrow(() -> new NotFoundException("encounter not found"));
        // FK garante a pessoa; sem ela o banco estaria inconsistente (500).
        Patient patient = patients.findById(encounter.patientId()).orElseThrow();
        return new EncounterReport(encounter, patient, records.findByPatientId(patient.id()).orElse(null));
    }
}
