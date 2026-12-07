package br.univates.medicalfield.clinical.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import br.univates.medicalfield.clinical.domain.Assessment;
import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.Medication;
import br.univates.medicalfield.clinical.domain.MedicationAdministration;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.domain.NewPatient;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.domain.PatientSummary;
import br.univates.medicalfield.clinical.error.ConflictException;
import br.univates.medicalfield.clinical.error.NotFoundException;
import br.univates.medicalfield.clinical.error.UnprocessableException;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.MedicationRepository;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.EncounterService;
import br.univates.medicalfield.clinical.service.MedicalRecordService;
import br.univates.medicalfield.clinical.service.PatientService;

class ControllersTest {

    static final AuthenticatedProfessional PROF = new AuthenticatedProfessional("RES0001", "rescuer", "Bruno", "rescuer");
    static final UUID PATIENT = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001");
    static final OffsetDateTime T0 = OffsetDateTime.parse("2026-12-07T13:00:00Z");

    final MedicationRepository medications = mock(MedicationRepository.class);
    final PatientService patients = mock(PatientService.class);
    final MedicalRecordService records = mock(MedicalRecordService.class);
    final EncounterService encounters = mock(EncounterService.class);

    final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new MedicationController(medications), new PatientController(patients),
                    new MedicalRecordController(records), new EncounterController(encounters))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b) {
        return b.requestAttr(AuthenticatedProfessional.ATTRIBUTE, PROF).contentType(MediaType.APPLICATION_JSON);
    }

    static Patient patient() {
        return new Patient(PATIENT, "Marcos Pereira", LocalDate.parse("1971-03-14"), null, "male", null, null, null,
                null, "Lúcia", null, 1, T0, "RES0001", T0, "RES0001");
    }

    @Test
    void listMedicationsInSnakeCase() throws Exception {
        when(medications.findAllActive()).thenReturn(List.of(
                new Medication(UUID.randomUUID(), "Adrenalina", "epinefrina", "Ampola 1 mg/mL", "intravenous")));

        mvc.perform(authed(get("/medicamento")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].active_ingredient").value("epinefrina"))
                .andExpect(jsonPath("$[0].default_route").value("intravenous"));
    }

    @Test
    void createPatientReadsSnakeCaseAndUsesProfessionalFromToken() throws Exception {
        when(patients.create(any(), eq("RES0001"))).thenReturn(patient());

        mvc.perform(authed(post("/pessoa")).content("""
                {"name":"Marcos Pereira","birth_date":"1971-03-14","sex":"male","emergency_contact_name":"Lúcia"}
                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(PATIENT.toString()))
                .andExpect(jsonPath("$.birth_date").value("1971-03-14"))
                .andExpect(jsonPath("$.emergency_contact_name").value("Lúcia"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.modified_at").value("2026-12-07T13:00:00Z"));

        ArgumentCaptor<NewPatient> req = ArgumentCaptor.forClass(NewPatient.class);
        verify(patients).create(req.capture(), eq("RES0001"));
        org.assertj.core.api.Assertions.assertThat(req.getValue().birthDate()).isEqualTo(LocalDate.parse("1971-03-14"));
        org.assertj.core.api.Assertions.assertThat(req.getValue().emergencyContactName()).isEqualTo("Lúcia");
    }

    @Test
    void invalidJsonIs400() throws Exception {
        mvc.perform(authed(post("/pessoa")).content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid JSON body"));
    }

    @Test
    void wrongTypeIs400() throws Exception {
        mvc.perform(authed(post("/pessoa")).content("{\"name\":\"x\",\"birth_date\":\"ontem\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid JSON body"));
    }

    @Test
    void validationErrorsAre400WithDetails() throws Exception {
        when(patients.create(any(), any())).thenThrow(new ValidationException(List.of("name: is required")));
        mvc.perform(authed(post("/pessoa")).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid request"))
                .andExpect(jsonPath("$.details[0]").value("name: is required"));
    }

    @Test
    void listMedicalRecordsWithPatient() throws Exception {
        when(records.list()).thenReturn(List.of(new MedicalRecord(UUID.randomUUID(), PATIENT, "O+",
                List.of("dipirona"), List.of(), List.of("losartana 50 mg"), null, 1, T0, "RES0001", T0, "RES0001",
                new PatientSummary(PATIENT, "Marcos Pereira", LocalDate.parse("1971-03-14"), null, "male"))));

        mvc.perform(authed(get("/prontuario")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].blood_type").value("O+"))
                .andExpect(jsonPath("$[0].allergies[0]").value("dipirona"))
                .andExpect(jsonPath("$[0].continuous_medications[0]").value("losartana 50 mg"))
                .andExpect(jsonPath("$[0].patient.name").value("Marcos Pereira"));
    }

    @Test
    void medicalRecordNotFoundIs404() throws Exception {
        when(records.getByPatient(PATIENT)).thenThrow(new NotFoundException("medical record not found"));
        mvc.perform(authed(get("/prontuario/" + PATIENT)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("medical record not found"));
    }

    @Test
    void badUuidInPathIs400() throws Exception {
        mvc.perform(authed(get("/prontuario/nao-e-uuid")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid path parameter: id"));
    }

    @Test
    void conflictAndUnprocessable() throws Exception {
        when(records.create(any(), any())).thenThrow(new ConflictException("medical record already exists"));
        mvc.perform(authed(post("/prontuario")).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("medical record already exists"));

        when(encounters.create(any(), any())).thenThrow(new UnprocessableException("patient not found"));
        mvc.perform(authed(post("/atendimento")).content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("patient not found"));
    }

    @Test
    void duplicatePrimaryKeyFromDatabaseIs409() throws Exception {
        when(patients.create(any(), any())).thenThrow(new DuplicateKeyException(
                "duplicate key value violates unique constraint \"patient_pkey\""));
        mvc.perform(authed(post("/pessoa")).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("resource already exists"));
    }

    @Test
    void duplicateCpfFromDatabaseIs422WithoutLeakingDetails() throws Exception {
        when(patients.create(any(), any())).thenThrow(new DuplicateKeyException(
                "duplicate key value violates unique constraint \"patient_cpf_key\" detail with cpf"));
        mvc.perform(authed(post("/pessoa")).content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("duplicated unique field (cpf, cns or patient's medical record)"));
    }

    @Test
    void unexpectedErrorIs500WithoutLeakingDetails() throws Exception {
        when(medications.findAllActive()).thenThrow(new IllegalStateException("connection refused to 10.0.0.3"));
        mvc.perform(authed(get("/medicamento")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("internal error"));
    }

    @Test
    void methodNotAllowedIsJson() throws Exception {
        mvc.perform(authed(put("/medicamento")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("method not allowed"));
    }

    @Test
    void encountersOfPatientWithChildren() throws Exception {
        UUID enc = UUID.randomUUID();
        Assessment a = new Assessment(UUID.randomUUID(), enc, "RES0001", T0, 150, 95, 110, 22, 94,
                new BigDecimal("36.8"), 140, 7, 4, 5, 6, 15, null, T0);
        MedicationAdministration m = new MedicationAdministration(UUID.randomUUID(), enc, UUID.randomUUID(), "AAS",
                "RES0001", T0, new BigDecimal("100.000"), "mg", "oral", null, T0);
        Encounter e = new Encounter(enc, PATIENT, "Marcos Pereira", "RES0001", T0, "BR-386",
                new BigDecimal("-29.467100"), new BigDecimal("-51.961300"), "Dor torácica", "manchester", "orange",
                null, null, null, T0, T0, List.of(a), List.of(m));
        when(encounters.listByPatient(PATIENT)).thenReturn(List.of(e));

        mvc.perform(authed(get("/atendimento/" + PATIENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].patient_name").value("Marcos Pereira"))
                .andExpect(jsonPath("$[0].triage_color").value("orange"))
                .andExpect(jsonPath("$[0].assessments[0].glasgow_total").value(15))
                .andExpect(jsonPath("$[0].assessments[0].spo2").value(94))
                .andExpect(jsonPath("$[0].medication_administrations[0].medication_name").value("AAS"))
                .andExpect(jsonPath("$[0].medication_administrations[0].dose_unit").value("mg"));
    }

    @Test
    void listAllEncounters() throws Exception {
        when(encounters.listAll()).thenReturn(List.of());
        mvc.perform(authed(get("/atendimento"))).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void createEncounterParsesNestedChildren() throws Exception {
        when(encounters.create(any(), eq("RES0001"))).thenReturn(null);
        mvc.perform(authed(post("/atendimento")).content("""
                {"patient_id":"%s","started_at":"2026-12-07T10:00:00-03:00","chief_complaint":"Dor",
                 "triage_protocol":"start","triage_color":"red",
                 "assessments":[{"measured_at":"2026-12-07T10:02:00-03:00","spo2":90,"glasgow_eye":2,"glasgow_verbal":2,"glasgow_motor":4}],
                 "medication_administrations":[{"medication_id":"%s","administered_at":"2026-12-07T10:05:00-03:00","dose":0.5,"dose_unit":"mg","route":"intravenous"}]}
                """.formatted(PATIENT, UUID.randomUUID())))
                .andExpect(status().isCreated());

        ArgumentCaptor<NewEncounter> req = ArgumentCaptor.forClass(NewEncounter.class);
        verify(encounters).create(req.capture(), eq("RES0001"));
        NewEncounter e = req.getValue();
        org.assertj.core.api.Assertions.assertThat(e.assessments()).singleElement()
                .satisfies(a -> org.assertj.core.api.Assertions.assertThat(a.glasgowMotor()).isEqualTo(4));
        org.assertj.core.api.Assertions.assertThat(e.medicationAdministrations()).singleElement()
                .satisfies(m -> org.assertj.core.api.Assertions.assertThat(m.dose()).isEqualByComparingTo("0.5"));
    }
}
