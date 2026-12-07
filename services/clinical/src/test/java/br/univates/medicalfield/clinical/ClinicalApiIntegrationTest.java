package br.univates.medicalfield.clinical;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.univates.medicalfield.clinical.security.JwtTestTokens;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O serviço inteiro (filtros, controllers, JDBC) contra o Postgres do compose, por HTTP.
 * Roda só com IT_DATABASE_URL (JDBC), IT_DATABASE_USER e IT_DATABASE_PASSWORD.
 * Os registros clínicos criados são apagados no fim; audit.access_log é só inserção,
 * então os testes usam request_id únicos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "IT_DATABASE_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClinicalApiIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("IT_DATABASE_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("IT_DATABASE_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("IT_DATABASE_PASSWORD"));
        registry.add("medicalfield.jwt-secret", () -> JwtTestTokens.SECRET);
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcClient jdbc;

    final HttpClient http = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();
    final String token = JwtTestTokens.valid("RES0001");
    final List<UUID> createdPatients = new ArrayList<>();

    record Response(int status, JsonNode body, String requestId) {
    }

    Response call(String method, String path, String body, String requestId, boolean auth) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (requestId != null) {
            b.header("X-Request-ID", requestId);
        }
        if (auth) {
            b.header("Authorization", "Bearer " + token);
        }
        HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode node = res.body().isEmpty() ? null : json.readTree(res.body());
        return new Response(res.statusCode(), node, res.headers().firstValue("X-Request-ID").orElse(null));
    }

    Response call(String method, String path, String body) throws Exception {
        return call(method, path, body, null, true);
    }

    /** A gravação no banco é assíncrona: espera a linha aparecer. */
    Map<String, Object> accessLog(String requestId) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            var row = jdbc.sql("""
                    SELECT service, source, professional_id, method, route, status, duration_ms
                    FROM audit.access_log WHERE request_id = ?
                    """).param(requestId).query().listOfRows();
            if (!row.isEmpty()) {
                return row.getFirst();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("access_log sem request_id " + requestId);
    }

    @Test
    void requestWithoutTokenIs401AndAudited() throws Exception {
        String requestId = "it-clinical-" + UUID.randomUUID();
        Response res = call("GET", "/prontuario?x=1", null, requestId, false);

        assertThat(res.status()).isEqualTo(401);
        assertThat(res.body().get("error").asString()).isEqualTo("missing bearer token");
        assertThat(res.requestId()).isEqualTo(requestId);

        Map<String, Object> row = accessLog(requestId);
        assertThat(row).containsEntry("service", "clinical").containsEntry("source", "server")
                .containsEntry("method", "GET").containsEntry("route", "/prontuario")
                .containsEntry("status", 401);
        assertThat(row.get("professional_id")).isNull();
    }

    @Test
    void createPersonRecordAndEncounterThenListEverything() throws Exception {
        UUID patientId = UUID.randomUUID();
        createdPatients.add(patientId);

        // pessoa
        String requestId = "it-clinical-" + UUID.randomUUID();
        Response patient = call("POST", "/pessoa", """
                {"id":"%s","name":"Paciente de Teste","estimated_age":40,"sex":"female"}
                """.formatted(patientId), requestId, true);
        assertThat(patient.status()).isEqualTo(201);
        assertThat(patient.body().get("version").asInt()).isEqualTo(1);
        assertThat(patient.body().get("created_by").asString()).isEqualTo("RES0001");
        assertThat(accessLog(requestId)).containsEntry("professional_id", "RES0001")
                .containsEntry("status", 201);

        // mesmo id de novo: conflito
        assertThat(call("POST", "/pessoa", "{\"id\":\"%s\",\"name\":\"X\"}".formatted(patientId)).status())
                .isEqualTo(409);

        // prontuário (arrays text[] vão e voltam)
        UUID recordId = UUID.randomUUID();
        Response record = call("POST", "/prontuario", """
                {"id":"%s","patient_id":"%s","blood_type":"AB-","allergies":["penicilina","látex"],"comorbidities":[]}
                """.formatted(recordId, patientId));
        assertThat(record.status()).isEqualTo(201);
        assertThat(record.body().get("allergies").toString()).isEqualTo("[\"penicilina\",\"látex\"]");
        assertThat(record.body().get("patient").get("name").asString()).isEqualTo("Paciente de Teste");
        // reenvio do mesmo prontuário: 409; outro prontuário para a mesma pessoa: 422 (não foi criado)
        assertThat(call("POST", "/prontuario", "{\"id\":\"%s\",\"patient_id\":\"%s\"}".formatted(recordId, patientId))
                .status()).isEqualTo(409);
        assertThat(call("POST", "/prontuario", "{\"patient_id\":\"%s\"}".formatted(patientId)).status())
                .isEqualTo(422);

        // atendimento com avaliação e medicação do seed
        Response meds = call("GET", "/medicamento", null);
        assertThat(meds.status()).isEqualTo(200);
        String medicationId = meds.body().get(0).get("id").asString();
        Response encounter = call("POST", "/atendimento", """
                {"patient_id":"%s","started_at":"2026-12-07T10:00:00-03:00","chief_complaint":"Queda de altura",
                 "triage_protocol":"manchester","triage_color":"yellow","latitude":-29.4671,"longitude":-51.9613,
                 "assessments":[{"measured_at":"2026-12-07T10:03:00-03:00","heart_rate":98,"temperature":36.5,
                                 "glasgow_eye":4,"glasgow_verbal":4,"glasgow_motor":6}],
                 "medication_administrations":[{"medication_id":"%s","administered_at":"2026-12-07T10:05:00-03:00",
                                                "dose":1.5,"dose_unit":"mg","route":"intravenous"}]}
                """.formatted(patientId, medicationId));
        assertThat(encounter.status()).isEqualTo(201);
        JsonNode e = encounter.body();
        assertThat(e.get("professional_id").asString()).isEqualTo("RES0001");
        assertThat(e.get("patient_name").asString()).isEqualTo("Paciente de Teste");
        assertThat(e.get("started_at").asString()).isEqualTo("2026-12-07T13:00:00Z");
        assertThat(e.get("assessments").get(0).get("glasgow_total").asInt()).as("coluna gerada").isEqualTo(14);
        assertThat(e.get("medication_administrations").get(0).get("medication_name").asString()).isNotBlank();
        assertThat(e.get("medication_administrations").get(0).get("dose").decimalValue()).isEqualByComparingTo("1.5");

        // dados da ficha (rota interna usada pelo document)
        Response report = call("GET", "/interno/ficha/" + e.get("id").asString(), null);
        assertThat(report.status()).isEqualTo(200);
        assertThat(report.body().at("/encounter/assessments/0/glasgow_total").asInt()).isEqualTo(14);
        assertThat(report.body().at("/patient/name").asString()).isEqualTo("Paciente de Teste");
        assertThat(report.body().at("/medical_record/blood_type").asString()).isEqualTo("AB-");
        assertThat(call("GET", "/interno/ficha/" + UUID.randomUUID(), null).status()).isEqualTo(404);

        // listagens
        Response byPatient = call("GET", "/atendimento/" + patientId, null);
        assertThat(byPatient.status()).isEqualTo(200);
        assertThat(byPatient.body().size()).isEqualTo(1);
        assertThat(call("GET", "/prontuario/" + patientId, null).body().get("blood_type").asString()).isEqualTo("AB-");
        assertThat(call("GET", "/prontuario", null).body().toString()).contains(patientId.toString());
        assertThat(call("GET", "/atendimento", null).body().toString()).contains(e.get("id").asString());
    }

    @Test
    void validationAndReferenceErrors() throws Exception {
        Response invalid = call("POST", "/atendimento", "{\"triage_protocol\":\"start\",\"triage_color\":\"blue\"}");
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.body().get("details").toString()).contains("patient_id: is required");

        Response unknownPatient = call("POST", "/prontuario", "{\"patient_id\":\"%s\"}".formatted(UUID.randomUUID()));
        assertThat(unknownPatient.status()).isEqualTo(422);

        assertThat(call("GET", "/atendimento/" + UUID.randomUUID(), null).status()).isEqualTo(404);
        assertThat(call("GET", "/prontuario/nao-e-uuid", null).status()).isEqualTo(400);
    }

    @AfterAll
    void cleanUp() {
        for (UUID patientId : createdPatients) {
            jdbc.sql("""
                    DELETE FROM clinical.medication_administration
                    WHERE encounter_id IN (SELECT id FROM clinical.encounter WHERE patient_id = ?)
                    """).param(patientId).update();
            jdbc.sql("""
                    DELETE FROM clinical.assessment
                    WHERE encounter_id IN (SELECT id FROM clinical.encounter WHERE patient_id = ?)
                    """).param(patientId).update();
            jdbc.sql("DELETE FROM clinical.encounter WHERE patient_id = ?").param(patientId).update();
            jdbc.sql("DELETE FROM clinical.medical_record WHERE patient_id = ?").param(patientId).update();
            jdbc.sql("DELETE FROM clinical.patient WHERE id = ?").param(patientId).update();
        }
    }
}
