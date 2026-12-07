package br.univates.medicalfield.clinical.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.univates.medicalfield.clinical.audit.AccessLogEntry;
import br.univates.medicalfield.clinical.audit.AccessLogSink;
import br.univates.medicalfield.clinical.domain.Assessment;
import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.MedicationAdministration;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.grpc.v1.ClinicalServiceGrpc;
import br.univates.medicalfield.clinical.grpc.v1.EncounterDetails;
import br.univates.medicalfield.clinical.grpc.v1.EncounterRequest;
import br.univates.medicalfield.clinical.repository.EncounterRepository;
import br.univates.medicalfield.clinical.repository.MedicalRecordRepository;
import br.univates.medicalfield.clinical.repository.PatientRepository;
import br.univates.medicalfield.clinical.security.JwtTestTokens;
import br.univates.medicalfield.clinical.security.JwtValidator;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;

/** A cadeia gRPC (RequestId → AccessLog → JWT → serviço) montada como no servidor real, sem rede. */
class GrpcChainTest {

    static final OffsetDateTime T0 = OffsetDateTime.parse("2026-12-07T13:00:00Z");
    static final UUID ENCOUNTER = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a3001");
    static final UUID PATIENT = UUID.fromString("0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001");
    static final String ROUTE = "/medicalfield.clinical.v1.ClinicalService/GetEncounterDetails";

    final List<AccessLogEntry> logged = new CopyOnWriteArrayList<>();
    final AccessLogSink sink = logged::add;
    final EncounterRepository encounters = mock(EncounterRepository.class);
    final PatientRepository patients = mock(PatientRepository.class);
    final MedicalRecordRepository records = mock(MedicalRecordRepository.class);

    Server server;
    ManagedChannel channel;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(GrpcChain.intercept(new ClinicalGrpcService(encounters, patients, records), sink,
                        new JwtValidator(JwtTestTokens.SECRET), Clock.fixed(Instant.parse("2026-12-07T13:00:00Z"),
                                ZoneOffset.UTC)))
                .build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }

    @AfterEach
    void stop() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    EncounterDetails call(String token, String requestId, String encounterId) {
        Metadata md = new Metadata();
        if (token != null) {
            md.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + token);
        }
        if (requestId != null) {
            md.put(Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER), requestId);
        }
        return ClinicalServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(md))
                .getEncounterDetails(EncounterRequest.newBuilder().setEncounterId(encounterId).build());
    }

    AccessLogEntry onlyEntry() {
        assertThat(logged).hasSize(1);
        return logged.getFirst();
    }

    void stored() {
        Assessment a = new Assessment(UUID.randomUUID(), ENCOUNTER, "RES0001", T0.plusMinutes(2), 150, 95, 110, 22, 94,
                new BigDecimal("36.8"), null, 7, 4, 5, 6, 15, "consciente", T0);
        MedicationAdministration m = new MedicationAdministration(UUID.randomUUID(), ENCOUNTER, UUID.randomUUID(),
                "Dipirona", "RES0001", T0.plusMinutes(5), new BigDecimal("1.000"), "g", "intravenous", null, T0);
        when(encounters.findById(ENCOUNTER)).thenReturn(Optional.of(new Encounter(ENCOUNTER, PATIENT, "Marcos",
                "RES0001", T0, "BR-386, km 350", new BigDecimal("-29.467100"), new BigDecimal("-51.961300"),
                "Dor torácica", "manchester", "orange", null, null, null, T0, T0, List.of(a), List.of(m))));
        when(patients.findById(PATIENT)).thenReturn(Optional.of(new Patient(PATIENT, "Marcos Pereira",
                LocalDate.parse("1971-03-14"), null, "male", "52998224725", null, "51999990001",
                "marcos@example.com", "Lúcia", "51999990002", 1, T0, "RES0001", T0, "RES0001")));
        when(records.findByPatientId(PATIENT)).thenReturn(Optional.of(new MedicalRecord(UUID.randomUUID(), PATIENT,
                "O+", List.of("dipirona"), List.of("hipertensão"), List.of(), null, 1, T0, "RES0001", T0, "RES0001",
                null)));
    }

    @Test
    void withoutTokenIsUnauthenticatedAndAudited() {
        assertThatThrownBy(() -> call(null, "req-grpc-1", ENCOUNTER.toString()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));

        AccessLogEntry e = onlyEntry();
        assertThat(e.service()).isEqualTo("clinical");
        assertThat(e.source()).isEqualTo("server");
        assertThat(e.method()).isEqualTo("GRPC");
        assertThat(e.route()).isEqualTo(ROUTE);
        assertThat(e.status()).isEqualTo(401);
        assertThat(e.professionalId()).isNull();
        assertThat(e.requestId()).as("mesmo id da requisição HTTP do document").isEqualTo("req-grpc-1");
        assertThat(e.timestamp()).isEqualTo(Instant.parse("2026-12-07T13:00:00Z"));
    }

    @Test
    void invalidTokenIsUnauthenticated() {
        assertThatThrownBy(() -> call("not-a-jwt", null, ENCOUNTER.toString()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
        assertThat(onlyEntry().status()).isEqualTo(401);
    }

    @Test
    void returnsTheFullEncounterForTheReport() {
        stored();

        EncounterDetails d = call(JwtTestTokens.valid("CRM12345"), "req-grpc-2", ENCOUNTER.toString());

        assertThat(d.getEncounterId()).isEqualTo(ENCOUNTER.toString());
        assertThat(d.getProfessionalId()).isEqualTo("RES0001");
        assertThat(d.getStartedAt()).isEqualTo("2026-12-07T13:00:00Z");
        assertThat(d.getTriageColor()).isEqualTo("orange");
        assertThat(d.getLatitude()).isEqualTo("-29.4671");
        assertThat(d.getDestination()).isEmpty();
        assertThat(d.getPatient().getName()).isEqualTo("Marcos Pereira");
        assertThat(d.getPatient().getBirthDate()).isEqualTo("1971-03-14");
        assertThat(d.getPatient().hasEstimatedAge()).isFalse();
        assertThat(d.getPatient().getEmail()).isEqualTo("marcos@example.com");
        assertThat(d.getAssessmentsList()).singleElement().satisfies(a -> {
            assertThat(a.getHeartRate()).isEqualTo(110);
            assertThat(a.getGlasgowTotal()).isEqualTo(15);
            assertThat(a.hasBloodGlucose()).isFalse();
            assertThat(a.getTemperature()).isEqualTo("36.8");
            assertThat(a.getNotes()).isEqualTo("consciente");
        });
        assertThat(d.getMedicationAdministrationsList()).singleElement().satisfies(m -> {
            assertThat(m.getMedicationName()).isEqualTo("Dipirona");
            assertThat(m.getDose()).isEqualTo("1");
            assertThat(m.getRoute()).isEqualTo("intravenous");
        });
        assertThat(d.hasMedicalRecord()).isTrue();
        assertThat(d.getMedicalRecord().getAllergiesList()).containsExactly("dipirona");

        AccessLogEntry e = onlyEntry();
        assertThat(e.status()).isEqualTo(200);
        assertThat(e.professionalId()).isEqualTo("CRM12345");
        assertThat(e.requestId()).isEqualTo("req-grpc-2");
    }

    @Test
    void patientWithoutRecordHasNoRecordInTheAnswer() {
        stored();
        when(records.findByPatientId(PATIENT)).thenReturn(Optional.empty());
        assertThat(call(JwtTestTokens.valid("CRM12345"), null, ENCOUNTER.toString()).hasMedicalRecord()).isFalse();
    }

    @Test
    void unknownEncounterIsNotFound() {
        assertThatThrownBy(() -> call(JwtTestTokens.valid("CRM12345"), null, UUID.randomUUID().toString()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
        assertThat(onlyEntry().status()).isEqualTo(404);
    }

    @Test
    void malformedIdIsInvalidArgument() {
        assertThatThrownBy(() -> call(JwtTestTokens.valid("CRM12345"), null, "nao-e-uuid"))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThat(onlyEntry().status()).isEqualTo(400);
    }

    @Test
    void repositoryFailureIsInternalWithoutLeakingDetails() {
        when(encounters.findById(ENCOUNTER)).thenThrow(new IllegalStateException("connection refused to 10.0.0.3"));
        assertThatThrownBy(() -> call(JwtTestTokens.valid("CRM12345"), null, ENCOUNTER.toString()))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
                    assertThat(e.getStatus().getDescription()).doesNotContain("10.0.0.3");
                });
        assertThat(onlyEntry().status()).isEqualTo(500);
    }

    @Test
    void unsafeOrMissingRequestIdIsReplacedByUuid() {
        assertThatThrownBy(() -> call(null, "bad id; DROP TABLE", ENCOUNTER.toString()))
                .isInstanceOf(StatusRuntimeException.class);
        assertThatThrownBy(() -> call(null, null, ENCOUNTER.toString())).isInstanceOf(StatusRuntimeException.class);
        assertThat(logged).hasSize(2).allSatisfy(e -> assertThat(UUID.fromString(e.requestId())).isNotNull());
    }

    @Test
    void grpcCodesMapToHttpStatusInTheLog() {
        assertThat(GrpcStatus.toHttp(Status.Code.OK)).isEqualTo(200);
        assertThat(GrpcStatus.toHttp(Status.Code.UNAVAILABLE)).isEqualTo(503);
        assertThat(GrpcStatus.toHttp(Status.Code.CANCELLED)).isEqualTo(499);
        assertThat(GrpcStatus.toHttp(Status.Code.DATA_LOSS)).isEqualTo(500);
    }
}
