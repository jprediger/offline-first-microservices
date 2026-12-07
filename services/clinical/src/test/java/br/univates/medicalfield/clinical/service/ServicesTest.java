package br.univates.medicalfield.clinical.service;

import static br.univates.medicalfield.clinical.domain.Fixtures.MEDICATION_ID;
import static br.univates.medicalfield.clinical.domain.Fixtures.PATIENT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.Fixtures;
import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.domain.NewMedicalRecord;
import br.univates.medicalfield.clinical.domain.NewPatient;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.error.ConflictException;
import br.univates.medicalfield.clinical.error.NotFoundException;
import br.univates.medicalfield.clinical.error.UnprocessableException;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.MedicationRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;

class ServicesTest {

    static final Instant NOW = Instant.parse("2026-12-07T13:00:00Z");
    static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final String PROFESSIONAL = "RES0001";

    @Nested
    class PatientServiceTest {

        final PatientRepository patients = mock(PatientRepository.class);
        final PatientService service = new PatientService(patients, CLOCK);

        @Test
        void invalidRequestNeverReachesRepository() {
            NewPatient bad = new NewPatient(null, " ", null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> service.create(bad, PROFESSIONAL))
                    .isInstanceOfSatisfying(ValidationException.class,
                            e -> assertThat(e.details()).containsExactly("name: is required"));
            verify(patients, never()).insert(any());
        }

        @Test
        void createsWithServerControlledSyncColumns() {
            Patient created = service.create(Fixtures.patient(), PROFESSIONAL);

            ArgumentCaptor<Patient> saved = ArgumentCaptor.forClass(Patient.class);
            verify(patients).insert(saved.capture());
            Patient p = saved.getValue();
            assertThat(p.id()).isNotNull();
            assertThat(p.name()).isEqualTo("Marcos Pereira");
            assertThat(p.version()).isEqualTo(1);
            assertThat(p.createdBy()).isEqualTo(PROFESSIONAL);
            assertThat(p.modifiedBy()).isEqualTo(PROFESSIONAL);
            assertThat(p.createdAt()).isEqualTo(NOW_UTC);
            assertThat(p.modifiedAt()).isEqualTo(NOW_UTC);
            assertThat(created).isEqualTo(p);
        }

        @Test
        void keepsClientGeneratedId() {
            UUID id = UUID.randomUUID();
            NewPatient req = Fixtures.patient();
            req = new NewPatient(id, req.name(), req.birthDate(), req.estimatedAge(), req.sex(), req.cpf(), req.cns(),
                    req.phone(), req.email(), req.emergencyContactName(), req.emergencyContactPhone());
            assertThat(service.create(req, PROFESSIONAL).id()).isEqualTo(id);
        }

        @Test
        void existingIdIsConflict() {
            UUID id = UUID.randomUUID();
            when(patients.exists(id)).thenReturn(true);
            NewPatient req = Fixtures.patient();
            NewPatient withId = new NewPatient(id, req.name(), req.birthDate(), null, null, null, null, null, null,
                    null, null);
            assertThatThrownBy(() -> service.create(withId, PROFESSIONAL)).isInstanceOf(ConflictException.class);
            verify(patients, never()).insert(any());
        }

        @Test
        void cpfOfAnotherPatientIsUnprocessableNotConflict() {
            // 409 faria o client offline descartar a pessoa como "já enviada" sem ela existir.
            when(patients.existsByCpf("52998224725")).thenReturn(true);
            assertThatThrownBy(() -> service.create(Fixtures.patient(), PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("cpf");
            verify(patients, never()).insert(any());
        }

        @Test
        void cnsOfAnotherPatientIsUnprocessable() {
            when(patients.existsByCns("898001160660004")).thenReturn(true);
            NewPatient req = Fixtures.patient();
            NewPatient withCns = new NewPatient(null, req.name(), req.birthDate(), null, null, null, "898001160660004",
                    null, null, null, null);
            assertThatThrownBy(() -> service.create(withCns, PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("cns");
            verify(patients, never()).insert(any());
        }
    }

    @Nested
    class MedicalRecordServiceTest {

        final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
        final PatientRepository patients = mock(PatientRepository.class);
        final MedicalRecordService service = new MedicalRecordService(records, patients, CLOCK);

        @Test
        void unknownPatientIsUnprocessable() {
            assertThatThrownBy(() -> service.create(Fixtures.medicalRecord(), PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("patient");
            verify(records, never()).insert(any());
        }

        @Test
        void patientWithAnotherRecordIsUnprocessable() {
            when(patients.exists(PATIENT_ID)).thenReturn(true);
            when(records.existsForPatient(PATIENT_ID)).thenReturn(true);
            assertThatThrownBy(() -> service.create(Fixtures.medicalRecord(), PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("already has");
        }

        @Test
        void resendOfSameRecordIsConflict() {
            UUID id = UUID.randomUUID();
            NewMedicalRecord base = Fixtures.medicalRecord();
            NewMedicalRecord withId = new NewMedicalRecord(id, base.patientId(), base.bloodType(), base.allergies(),
                    base.comorbidities(), base.continuousMedications(), base.notes());
            when(records.exists(id)).thenReturn(true);
            when(patients.exists(PATIENT_ID)).thenReturn(true);
            when(records.existsForPatient(PATIENT_ID)).thenReturn(true);
            assertThatThrownBy(() -> service.create(withId, PROFESSIONAL)).isInstanceOf(ConflictException.class);
            verify(records, never()).insert(any());
        }

        @Test
        void createsAndReturnsTheStoredView() {
            when(patients.exists(PATIENT_ID)).thenReturn(true);
            MedicalRecord stored = mock(MedicalRecord.class);
            when(records.findByPatientId(PATIENT_ID)).thenReturn(Optional.of(stored));

            assertThat(service.create(Fixtures.medicalRecord(), PROFESSIONAL)).isSameAs(stored);

            ArgumentCaptor<MedicalRecord> saved = ArgumentCaptor.forClass(MedicalRecord.class);
            verify(records).insert(saved.capture());
            MedicalRecord r = saved.getValue();
            assertThat(r.id()).isNotNull();
            assertThat(r.patientId()).isEqualTo(PATIENT_ID);
            assertThat(r.allergies()).containsExactly("dipirona");
            assertThat(r.version()).isEqualTo(1);
            assertThat(r.createdBy()).isEqualTo(PROFESSIONAL);
            assertThat(r.modifiedAt()).isEqualTo(NOW_UTC);
        }

        @Test
        void validationComesFirst() {
            NewMedicalRecord bad = new NewMedicalRecord(null, null, null, null, null, null, null);
            assertThatThrownBy(() -> service.create(bad, PROFESSIONAL)).isInstanceOf(ValidationException.class);
        }

        @Test
        void getByPatientNotFound() {
            assertThatThrownBy(() -> service.getByPatient(PATIENT_ID)).isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    class EncounterServiceTest {

        final EncounterRepository encounters = mock(EncounterRepository.class);
        final PatientRepository patients = mock(PatientRepository.class);
        final MedicationRepository medications = mock(MedicationRepository.class);
        final EncounterService service = new EncounterService(encounters, patients, medications, CLOCK);

        private void happyPath() {
            when(patients.exists(PATIENT_ID)).thenReturn(true);
            when(medications.findExistingIds(anyCollection())).thenReturn(Set.of(MEDICATION_ID));
            when(encounters.findById(any())).thenReturn(Optional.of(mock(Encounter.class)));
        }

        @Test
        void createsEncounterWithChildrenSignedByProfessional() {
            happyPath();
            service.create(Fixtures.encounter(), PROFESSIONAL);

            ArgumentCaptor<Encounter> saved = ArgumentCaptor.forClass(Encounter.class);
            verify(encounters).insert(saved.capture());
            Encounter e = saved.getValue();
            assertThat(e.id()).isNotNull();
            assertThat(e.professionalId()).isEqualTo(PROFESSIONAL);
            assertThat(e.recordedAt()).as("sem recorded_at, vale a hora do servidor").isEqualTo(NOW_UTC);
            assertThat(e.assessments()).singleElement().satisfies(a -> {
                assertThat(a.id()).isNotNull();
                assertThat(a.encounterId()).isEqualTo(e.id());
                assertThat(a.professionalId()).isEqualTo(PROFESSIONAL);
                assertThat(a.glasgowTotal()).isEqualTo(15);
            });
            assertThat(e.medicationAdministrations()).singleElement().satisfies(m -> {
                assertThat(m.encounterId()).isEqualTo(e.id());
                assertThat(m.medicationId()).isEqualTo(MEDICATION_ID);
                assertThat(m.professionalId()).isEqualTo(PROFESSIONAL);
            });
            verify(encounters).findById(e.id());
        }

        @Test
        void unknownPatientIsUnprocessable() {
            assertThatThrownBy(() -> service.create(Fixtures.encounter(), PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("patient");
        }

        @Test
        void unknownMedicationIsUnprocessable() {
            when(patients.exists(PATIENT_ID)).thenReturn(true);
            when(medications.findExistingIds(anyCollection())).thenReturn(Set.of());
            assertThatThrownBy(() -> service.create(Fixtures.encounter(), PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining(MEDICATION_ID.toString());
            verify(encounters, never()).insert(any());
        }

        @Test
        void correctionMustPointToEncounterOfSamePatient() {
            happyPath();
            UUID other = UUID.randomUUID();
            NewEncounter e = Fixtures.encounter();
            NewEncounter correction = new NewEncounter(null, e.patientId(), e.startedAt(), null, null, null,
                    e.chiefComplaint(), e.triageProtocol(), e.triageColor(), null, null, other, null, List.of(),
                    List.of());

            assertThatThrownBy(() -> service.create(correction, PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("corrects_id");

            when(encounters.findPatientId(other)).thenReturn(Optional.of(UUID.randomUUID()));
            assertThatThrownBy(() -> service.create(correction, PROFESSIONAL))
                    .isInstanceOf(UnprocessableException.class).hasMessageContaining("same patient");

            when(encounters.findPatientId(other)).thenReturn(Optional.of(PATIENT_ID));
            service.create(correction, PROFESSIONAL);
            verify(encounters).insert(any());
        }

        @Test
        void existingIdIsConflict() {
            happyPath();
            UUID id = UUID.randomUUID();
            when(encounters.exists(id)).thenReturn(true);
            NewEncounter e = Fixtures.encounter();
            NewEncounter withId = new NewEncounter(id, e.patientId(), e.startedAt(), null, null, null,
                    e.chiefComplaint(), e.triageProtocol(), e.triageColor(), null, null, null, null, List.of(),
                    List.of());
            assertThatThrownBy(() -> service.create(withId, PROFESSIONAL)).isInstanceOf(ConflictException.class);
        }

        @Test
        void listByUnknownPatientIsNotFound() {
            assertThatThrownBy(() -> service.listByPatient(PATIENT_ID)).isInstanceOf(NotFoundException.class);
        }

        @Test
        void listByPatient() {
            when(patients.exists(PATIENT_ID)).thenReturn(true);
            when(encounters.findByPatientId(PATIENT_ID)).thenReturn(List.of());
            assertThat(service.listByPatient(PATIENT_ID)).isEmpty();
        }
    }
}
