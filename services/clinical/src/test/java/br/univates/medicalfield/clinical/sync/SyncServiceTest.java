package br.univates.medicalfield.clinical.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.domain.PatientSummary;
import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.MedicationRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;
import br.univates.medicalfield.clinical.service.EncounterService;
import br.univates.medicalfield.clinical.sync.strategy.ConflictResolutionStrategy;
import br.univates.medicalfield.clinical.sync.strategy.LastWriteWinsStrategy;
import br.univates.medicalfield.clinical.sync.strategy.ServerWinsStrategy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SyncServiceTest {

    static final Instant NOW = Instant.parse("2026-12-07T13:00:00Z");
    static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
    static final String PROFESSIONAL = "RES0001";
    static final UUID PATIENT = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001");
    static final UUID RECORD = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a2001");
    static final UUID ENCOUNTER = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a3001");

    static final JsonMapper JSON = JsonMapper.builder().build();

    final PatientRepository patients = mock(PatientRepository.class);
    final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
    final EncounterRepository encounters = mock(EncounterRepository.class);
    final MedicationRepository medications = mock(MedicationRepository.class);
    final EncounterService encounterService = mock(EncounterService.class);
    final SyncRepository sync = mock(SyncRepository.class);

    SyncService service(ConflictResolutionStrategy strategy) {
        PayloadReader reader = new PayloadReader(JSON);
        return new SyncService(
                List.of(new EncounterSync(encounters, patients, encounterService, reader),
                        new PatientSync(patients, sync, strategy, reader),
                        new MedicalRecordSync(records, patients, sync, strategy, reader)),
                sync, patients, records, medications,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    final SyncService service = service(new LastWriteWinsStrategy());

    static JsonNode json(String raw) {
        return JSON.readTree(raw);
    }

    static PushItem item(String operation, String entity, UUID entityId, Integer baseVersion,
            OffsetDateTime modifiedAt, String payload) {
        return new PushItem(UUID.randomUUID(), operation, entity, entityId, baseVersion, modifiedAt,
                payload == null ? null : json(payload));
    }

    static PushItem createPatient() {
        return item("create", "patient", PATIENT, null, NOW_UTC.minusMinutes(10),
                "{\"name\":\"Ana Souza\",\"sex\":\"female\",\"estimated_age\":30,\"version\":7}");
    }

    static PushItem createRecord() {
        return item("create", "medical_record", RECORD, null, NOW_UTC.minusMinutes(9),
                "{\"patient_id\":\"%s\",\"blood_type\":\"A+\",\"allergies\":[\"dipirona\"]}".formatted(PATIENT));
    }

    static PushItem createEncounter() {
        return item("create", "encounter", ENCOUNTER, null, NOW_UTC.minusMinutes(8), """
                {"patient_id":"%s","started_at":"2026-12-07T12:40:00Z","chief_complaint":"Queda",
                 "triage_protocol":"start","triage_color":"green"}
                """.formatted(PATIENT));
    }

    static Patient storedPatient(int version, OffsetDateTime modifiedAt, String modifiedBy) {
        return new Patient(PATIENT, "Ana Souza", null, 30, "female", null, null, "5199", null, null, null, version,
                modifiedAt, modifiedBy, NOW_UTC.minusDays(1), "RES0009");
    }

    static PushRequest request(PushItem... items) {
        return new PushRequest(NOW_UTC, List.of(items));
    }

    static PushResult single(PushResponse response) {
        assertThat(response.results()).hasSize(1);
        return response.results().getFirst();
    }

    @Nested
    class Create {

        @Test
        void insertsPatientWithServerControlledColumnsAndMarksCommand() {
            // Relógio do dispositivo 2 h adiantado: sent_at às 15:00, servidor às 13:00.
            PushItem item = item("create", "patient", PATIENT, null, NOW_UTC.plusHours(2).minusMinutes(10),
                    "{\"name\":\"Ana Souza\",\"sex\":\"female\",\"estimated_age\":30}");

            PushResult result = single(service.push(new PushRequest(NOW_UTC.plusHours(2), List.of(item)), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.APPLIED);
            assertThat(result.serverVersion()).isEqualTo(1);
            assertThat(result.commandId()).isEqualTo(item.commandId());
            ArgumentCaptor<Patient> saved = ArgumentCaptor.forClass(Patient.class);
            verify(patients).insert(saved.capture(), eq(NOW_UTC.plusHours(2).minusMinutes(10)));
            Patient p = saved.getValue();
            assertThat(p.id()).isEqualTo(PATIENT);
            assertThat(p.version()).isEqualTo(1);
            assertThat(p.modifiedAt()).as("corrigido pelo desvio").isEqualTo(NOW_UTC.minusMinutes(10));
            assertThat(p.modifiedBy()).isEqualTo(PROFESSIONAL);
            assertThat(p.createdBy()).isEqualTo(PROFESSIONAL);
            assertThat(p.createdAt()).isEqualTo(NOW_UTC);
            verify(sync).markProcessed(item.commandId(), "patient", PATIENT, "create", "applied", PROFESSIONAL);
        }

        @Test
        void processedCommandIsDuplicateAndWritesNothing() {
            PushItem item = createPatient();
            when(sync.isProcessed(item.commandId())).thenReturn(true);
            when(patients.findVersion(PATIENT)).thenReturn(Optional.of(3));

            PushResult result = single(service.push(request(item), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.DUPLICATE);
            assertThat(result.serverVersion()).isEqualTo(3);
            verify(patients, never()).insert(any(), any());
            verify(sync, never()).markProcessed(any(), any(), any(), any(), any(), any());
        }

        @Test
        void existingEntityIsDuplicateUpsertByUuid() {
            when(patients.findVersion(PATIENT)).thenReturn(Optional.of(2));

            PushResult result = single(service.push(request(createPatient()), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.DUPLICATE);
            assertThat(result.serverVersion()).isEqualTo(2);
            verify(patients, never()).insert(any(), any());
        }

        @Test
        void parentsFirstButAnsweredInRequestOrder() {
            PushItem encounter = createEncounter();
            PushItem record = createRecord();
            PushItem patient = createPatient();
            // Depois de inserida, a pessoa passa a existir para o prontuário e o atendimento.
            when(patients.exists(PATIENT)).thenReturn(true);

            PushResponse response = service.push(request(encounter, record, patient), PROFESSIONAL);

            assertThat(response.results()).extracting(PushResult::commandId)
                    .containsExactly(encounter.commandId(), record.commandId(), patient.commandId());
            assertThat(response.results()).extracting(PushResult::status).containsOnly(PushStatus.APPLIED);
            InOrder order = inOrder(patients, records, encounterService);
            order.verify(patients).insert(any(), any());
            order.verify(records).insert(any(), any());
            order.verify(encounterService).create(any(), eq(PROFESSIONAL));
        }

        @Test
        void encounterKeepsClientIdAndUsesItemTimeAsRecordedAt() {
            when(patients.exists(PATIENT)).thenReturn(true);
            PushItem item = createEncounter();

            assertThat(single(service.push(request(item), PROFESSIONAL)).status()).isEqualTo(PushStatus.APPLIED);

            ArgumentCaptor<NewEncounter> req = ArgumentCaptor.forClass(NewEncounter.class);
            verify(encounterService).create(req.capture(), eq(PROFESSIONAL));
            assertThat(req.getValue().id()).isEqualTo(ENCOUNTER);
            assertThat(req.getValue().recordedAt()).isEqualTo(item.modifiedAt());
            verify(sync).markProcessed(item.commandId(), "encounter", ENCOUNTER, "create", "applied", PROFESSIONAL);
        }

        @Test
        void missingParentIsMissingDependency() {
            PushResult record = single(service.push(request(createRecord()), PROFESSIONAL));
            assertThat(record.status()).isEqualTo(PushStatus.MISSING_DEPENDENCY);
            assertThat(record.message()).contains("patient");

            PushResult encounter = single(service.push(request(createEncounter()), PROFESSIONAL));
            assertThat(encounter.status()).isEqualTo(PushStatus.MISSING_DEPENDENCY);
            verify(encounterService, never()).create(any(), any());
            verify(sync, never()).markProcessed(any(), any(), any(), any(), any(), any());
        }

        @Test
        void correctionOfUnknownEncounterIsMissingDependency() {
            when(patients.exists(PATIENT)).thenReturn(true);
            PushItem item = item("create", "encounter", ENCOUNTER, null, NOW_UTC, """
                    {"patient_id":"%s","started_at":"2026-12-07T12:40:00Z","chief_complaint":"Queda",
                     "triage_protocol":"start","triage_color":"green","corrects_id":"%s"}
                    """.formatted(PATIENT, UUID.randomUUID()));

            assertThat(single(service.push(request(item), PROFESSIONAL)).status())
                    .isEqualTo(PushStatus.MISSING_DEPENDENCY);
        }

        @Test
        void patientWithAnotherRecordIsRejected() {
            when(patients.exists(PATIENT)).thenReturn(true);
            when(records.existsForPatient(PATIENT)).thenReturn(true);

            PushResult result = single(service.push(request(createRecord()), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.REJECTED);
            verify(records, never()).insert(any(), any());
        }

        @Test
        void invalidPayloadIsRejectedWithDetails() {
            PushItem item = item("create", "patient", PATIENT, null, NOW_UTC, "{\"name\":\" \",\"cpf\":\"123\"}");

            PushResult result = single(service.push(request(item), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.REJECTED);
            assertThat(result.message()).contains("name: is required").contains("cpf: must have 11 digits");
            verify(patients, never()).insert(any(), any());
        }

        @Test
        void payloadIdMustMatchEntityId() {
            PushItem item = item("create", "patient", PATIENT, null, NOW_UTC,
                    "{\"id\":\"%s\",\"name\":\"Ana\"}".formatted(UUID.randomUUID()));
            assertThat(single(service.push(request(item), PROFESSIONAL)).message()).contains("entity_id");
        }

        @Test
        void unreadablePayloadIsRejected() {
            PushItem item = item("create", "patient", PATIENT, null, NOW_UTC, "{\"birth_date\":\"ontem\"}");
            assertThat(single(service.push(request(item), PROFESSIONAL)).status()).isEqualTo(PushStatus.REJECTED);
            PushItem noPayload = item("create", "patient", PATIENT, null, NOW_UTC, null);
            assertThat(single(service.push(request(noPayload), PROFESSIONAL)).status()).isEqualTo(PushStatus.REJECTED);
        }

        @Test
        void duplicatedCpfFromDatabaseIsRejected() {
            when(patients.findVersion(PATIENT)).thenReturn(Optional.empty());
            org.mockito.Mockito.doThrow(new DuplicateKeyException("patient_cpf_key")).when(patients).insert(any(), any());

            PushResult result = single(service.push(request(createPatient()), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.REJECTED);
            assertThat(result.message()).doesNotContain("patient_cpf_key");
        }

        @Test
        void sameCommandCommittedByAConcurrentPushIsDuplicate() {
            PushItem item = createPatient();
            org.mockito.Mockito.doThrow(new DuplicateKeyException("processed_command_pkey")).when(sync)
                    .markProcessed(any(), any(), any(), any(), any(), any());
            // A primeira consulta (dentro da transação) não acha; a segunda, depois do erro, acha.
            when(sync.isProcessed(item.commandId())).thenReturn(false, true);

            assertThat(single(service.push(request(item), PROFESSIONAL)).status()).isEqualTo(PushStatus.DUPLICATE);
        }
    }

    @Nested
    class Update {

        static PushItem updatePatient(int baseVersion, OffsetDateTime modifiedAt) {
            return item("update", "patient", PATIENT, baseVersion, modifiedAt,
                    "{\"name\":\"Ana Souza\",\"sex\":\"female\",\"estimated_age\":31,\"phone\":\"5188\"}");
        }

        @Test
        void currentBaseVersionAppliesWithoutConflict() {
            when(patients.findByIdForUpdate(PATIENT))
                    .thenReturn(Optional.of(storedPatient(2, NOW_UTC.minusHours(1), "RES0009")));
            PushItem item = updatePatient(2, NOW_UTC.minusMinutes(1));

            PushResult result = single(service.push(request(item), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.APPLIED);
            assertThat(result.serverVersion()).isEqualTo(3);
            ArgumentCaptor<Patient> saved = ArgumentCaptor.forClass(Patient.class);
            verify(patients).update(saved.capture(), eq(item.modifiedAt()));
            assertThat(saved.getValue().version()).isEqualTo(3);
            assertThat(saved.getValue().phone()).isEqualTo("5188");
            assertThat(saved.getValue().estimatedAge()).isEqualTo(31);
            assertThat(saved.getValue().createdBy()).as("criação não muda").isEqualTo("RES0009");
            assertThat(saved.getValue().modifiedBy()).isEqualTo(PROFESSIONAL);
            verify(sync, never()).recordConflict(any());
            verify(sync).markProcessed(item.commandId(), "patient", PATIENT, "update", "applied", PROFESSIONAL);
        }

        @Test
        void staleBaseVersionWithNewerClientChangeIsAppliedByLastWriteWins() {
            when(patients.findByIdForUpdate(PATIENT))
                    .thenReturn(Optional.of(storedPatient(3, NOW_UTC.minusHours(1), "RES0009")));
            PushItem item = updatePatient(2, NOW_UTC.minusMinutes(5));

            PushResult result = single(service.push(new PushRequest(NOW_UTC.minusSeconds(2), List.of(item)),
                    PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.CONFLICT_RESOLVED);
            assertThat(result.outcome()).isEqualTo("client_applied");
            assertThat(result.serverVersion()).isEqualTo(4);
            verify(patients).update(any(), any());

            ArgumentCaptor<SyncConflict> conflict = ArgumentCaptor.forClass(SyncConflict.class);
            verify(sync).recordConflict(conflict.capture());
            SyncConflict c = conflict.getValue();
            assertThat(c.commandId()).isEqualTo(item.commandId());
            assertThat(c.entity()).isEqualTo("patient");
            assertThat(c.strategy()).isEqualTo("last-write-wins");
            assertThat(c.outcome()).isEqualTo("client_applied");
            assertThat(c.serverVersion()).isEqualTo(3);
            assertThat(c.clientBaseVersion()).isEqualTo(2);
            assertThat(c.serverModifiedAt()).isEqualTo(NOW_UTC.minusHours(1));
            assertThat(c.clientModifiedAt()).isEqualTo(NOW_UTC.minusMinutes(5).plusSeconds(2));
            assertThat(c.clockSkewMs()).isEqualTo(2000);
            assertThat(c.professionalId()).isEqualTo(PROFESSIONAL);
            verify(sync).markProcessed(item.commandId(), "patient", PATIENT, "update", "client_applied", PROFESSIONAL);
        }

        @Test
        void staleBaseVersionWithOlderClientChangeKeepsServer() {
            when(patients.findByIdForUpdate(PATIENT))
                    .thenReturn(Optional.of(storedPatient(3, NOW_UTC.minusMinutes(1), "RES0009")));

            PushResult result = single(service.push(request(updatePatient(2, NOW_UTC.minusHours(2))), PROFESSIONAL));

            assertThat(result.status()).isEqualTo(PushStatus.CONFLICT_RESOLVED);
            assertThat(result.outcome()).isEqualTo("server_kept");
            assertThat(result.serverVersion()).isEqualTo(3);
            verify(patients, never()).update(any(), any());
            verify(sync).recordConflict(any());
        }

        @Test
        void serverWinsKeepsServerEvenWhenClientIsNewer() {
            when(patients.findByIdForUpdate(PATIENT))
                    .thenReturn(Optional.of(storedPatient(3, NOW_UTC.minusHours(5), "RES0009")));
            PushItem item = updatePatient(1, NOW_UTC);

            PushResult result = single(service(new ServerWinsStrategy()).push(request(item), PROFESSIONAL));

            assertThat(result.outcome()).isEqualTo("server_kept");
            verify(patients, never()).update(any(), any());
            ArgumentCaptor<SyncConflict> conflict = ArgumentCaptor.forClass(SyncConflict.class);
            verify(sync).recordConflict(conflict.capture());
            assertThat(conflict.getValue().strategy()).isEqualTo("server-wins");
            verify(sync).markProcessed(item.commandId(), "patient", PATIENT, "update", "server_kept", PROFESSIONAL);
        }

        @Test
        void unknownEntityIsMissingDependency() {
            assertThat(single(service.push(request(updatePatient(1, NOW_UTC)), PROFESSIONAL)).status())
                    .isEqualTo(PushStatus.MISSING_DEPENDENCY);
        }

        @Test
        void baseVersionIsRequiredAndCannotBeAhead() {
            when(patients.findByIdForUpdate(PATIENT))
                    .thenReturn(Optional.of(storedPatient(2, NOW_UTC, "RES0009")));
            PushItem noBase = item("update", "patient", PATIENT, null, NOW_UTC, "{\"name\":\"Ana\"}");
            assertThat(single(service.push(request(noBase), PROFESSIONAL)).message()).contains("base_version");
            assertThat(single(service.push(request(updatePatient(9, NOW_UTC)), PROFESSIONAL)).status())
                    .isEqualTo(PushStatus.REJECTED);
        }

        @Test
        void medicalRecordConflictAndPatientCannotChange() {
            MedicalRecord current = new MedicalRecord(RECORD, PATIENT, "A+", List.of("dipirona"), List.of(), List.of(),
                    null, 4, NOW_UTC.minusHours(3), "RES0009", NOW_UTC.minusDays(1), "RES0009",
                    new PatientSummary(PATIENT, "Ana", null, 30, "female"));
            when(records.findByIdForUpdate(RECORD)).thenReturn(Optional.of(current));

            PushItem changed = item("update", "medical_record", RECORD, 3, NOW_UTC.minusMinutes(1),
                    "{\"patient_id\":\"%s\",\"allergies\":[\"dipirona\",\"látex\"]}".formatted(PATIENT));
            PushResult result = single(service.push(request(changed), PROFESSIONAL));
            assertThat(result.status()).isEqualTo(PushStatus.CONFLICT_RESOLVED);
            assertThat(result.outcome()).isEqualTo("client_applied");
            ArgumentCaptor<MedicalRecord> saved = ArgumentCaptor.forClass(MedicalRecord.class);
            verify(records).update(saved.capture(), any());
            assertThat(saved.getValue().allergies()).containsExactly("dipirona", "látex");
            assertThat(saved.getValue().version()).isEqualTo(5);

            PushItem moved = item("update", "medical_record", RECORD, 4, NOW_UTC,
                    "{\"patient_id\":\"%s\"}".formatted(UUID.randomUUID()));
            assertThat(single(service.push(request(moved), PROFESSIONAL)).message()).contains("patient_id");
        }

        @Test
        void encounterIsImmutable() {
            PushItem item = item("update", "encounter", ENCOUNTER, 1, NOW_UTC, "{}");
            PushResult result = single(service.push(request(item), PROFESSIONAL));
            assertThat(result.status()).isEqualTo(PushStatus.REJECTED);
            assertThat(result.message()).contains("corrects_id");
        }
    }

    @Nested
    class Request {

        @Test
        void structuralProblemsRejectOnlyTheItem() {
            PushItem unknownEntity = item("create", "medication", UUID.randomUUID(), null, NOW_UTC, "{}");
            PushItem unknownOperation = item("delete", "patient", PATIENT, null, NOW_UTC, "{}");
            PushItem noEntityId = item("create", "patient", null, null, NOW_UTC, "{\"name\":\"Ana\"}");

            PushResponse response = service.push(request(unknownEntity, unknownOperation, noEntityId), PROFESSIONAL);

            assertThat(response.results()).extracting(PushResult::status).containsOnly(PushStatus.REJECTED);
            assertThat(response.results().get(0).message()).contains("entity");
            assertThat(response.results().get(1).message()).contains("operation");
            assertThat(response.results().get(2).message()).contains("entity_id");
        }

        @Test
        void sentAtAndCommandIdsAreRequired() {
            assertThatThrownBy(() -> service.push(new PushRequest(null, List.of()), PROFESSIONAL))
                    .isInstanceOfSatisfying(ValidationException.class,
                            e -> assertThat(e.details()).contains("sent_at: is required"));
            PushItem noCommand = new PushItem(null, "create", "patient", PATIENT, null, NOW_UTC, json("{}"));
            assertThatThrownBy(() -> service.push(request(noCommand), PROFESSIONAL))
                    .isInstanceOfSatisfying(ValidationException.class,
                            e -> assertThat(e.details()).contains("items[0].command_id: is required"));
        }

        @Test
        void batchSizeIsLimited() {
            PushItem[] many = new PushItem[PushRequest.MAX_ITEMS + 1];
            java.util.Arrays.setAll(many, i -> createPatient());
            assertThatThrownBy(() -> service.push(request(many), PROFESSIONAL))
                    .isInstanceOf(ValidationException.class);
        }

        @Test
        void emptyBatchIsFine() {
            assertThat(service.push(new PushRequest(NOW_UTC, null), PROFESSIONAL).results()).isEmpty();
        }
    }

    @Nested
    class Pull {

        @Test
        void cursorComesFromDatabaseAndSinceOverlaps() {
            OffsetDateTime dbNow = NOW_UTC.plusSeconds(1);
            when(sync.databaseNow()).thenReturn(dbNow);
            OffsetDateTime since = NOW_UTC.minusHours(1);

            PullResponse response = service.pull(since);

            assertThat(response.cursor()).isEqualTo(dbNow);
            OffsetDateTime from = since.minus(SyncService.PULL_OVERLAP);
            verify(medications).findChangedSince(from);
            verify(patients).findChangedSince(from);
            verify(records).findChangedSince(from);
        }

        @Test
        void withoutSinceIsAFullSnapshot() {
            when(sync.databaseNow()).thenReturn(NOW_UTC);
            service.pull(null);
            verify(medications).findChangedSince(isNull());
            verify(patients).findChangedSince(isNull());
            verify(records).findChangedSince(isNull());
            assertThat(SyncService.PULL_OVERLAP).isPositive().isLessThanOrEqualTo(Duration.ofMinutes(1));
        }
    }

    @Test
    void storedPatientIsSyncable() {
        // Patient e MedicalRecord entram direto na Strategy.
        assertThat(storedPatient(1, NOW_UTC, "X")).isInstanceOf(
                br.univates.medicalfield.clinical.sync.strategy.Syncable.class);
    }
}
