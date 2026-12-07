package br.univates.medicalfield.clinical.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.EncounterReport;
import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.error.NotFoundException;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;
import br.univates.medicalfield.clinical.service.EncounterReportService;

/** GET /interno/ficha/{id}: os dados da ficha que o document busca para gerar o PDF. */
class EncounterReportTest {

    static final OffsetDateTime T0 = OffsetDateTime.parse("2026-12-07T13:00:00Z");
    static final UUID ENCOUNTER = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a3001");
    static final UUID PATIENT = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001");

    final EncounterRepository encounters = mock(EncounterRepository.class);
    final PatientRepository patients = mock(PatientRepository.class);
    final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
    final EncounterReportService service = new EncounterReportService(encounters, patients, records);
    final MockMvc mvc = MockMvcBuilders.standaloneSetup(new EncounterReportController(service))
            .setControllerAdvice(new ApiExceptionHandler()).build();

    void stored(boolean withRecord) {
        when(encounters.findById(ENCOUNTER)).thenReturn(Optional.of(new Encounter(ENCOUNTER, PATIENT, "Marcos",
                "RES0001", T0, null, null, null, "Dor torácica", "manchester", "orange", null, null, null, T0, T0,
                List.of(), List.of())));
        when(patients.findById(PATIENT)).thenReturn(Optional.of(new Patient(PATIENT, "Marcos Pereira",
                LocalDate.parse("1971-03-14"), null, "male", null, null, null, "marcos@example.com", null, null, 1, T0,
                "RES0001", T0, "RES0001")));
        when(records.findByPatientId(PATIENT)).thenReturn(withRecord
                ? Optional.of(new MedicalRecord(UUID.randomUUID(), PATIENT, "O+", List.of("dipirona"), List.of(),
                        List.of(), null, 1, T0, "RES0001", T0, "RES0001", null))
                : Optional.empty());
    }

    @Test
    void serviceJoinsEncounterPatientAndRecord() {
        stored(true);
        EncounterReport report = service.get(ENCOUNTER);
        assertThat(report.encounter().id()).isEqualTo(ENCOUNTER);
        assertThat(report.patient().email()).isEqualTo("marcos@example.com");
        assertThat(report.medicalRecord().allergies()).containsExactly("dipirona");
    }

    @Test
    void unknownEncounterIsNotFound() {
        assertThatThrownBy(() -> service.get(ENCOUNTER)).isInstanceOf(NotFoundException.class)
                .hasMessage("encounter not found");
    }

    @Test
    void routeAnswersInSnakeCaseWithNullRecord() throws Exception {
        stored(false);
        mvc.perform(get("/interno/ficha/" + ENCOUNTER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.encounter.triage_color").value("orange"))
                .andExpect(jsonPath("$.patient.birth_date").value("1971-03-14"))
                .andExpect(jsonPath("$.patient.email").value("marcos@example.com"))
                .andExpect(jsonPath("$.medical_record").doesNotExist());
    }

    @Test
    void routeNotFound() throws Exception {
        mvc.perform(get("/interno/ficha/" + ENCOUNTER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("encounter not found"));
    }
}
