package br.univates.medicalfield.clinical;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
 * Critério de pronto do E5 contra o Postgres do compose: reenviar o mesmo lote não
 * duplica, e um conflito é resolvido pela estratégia e registrado em sync_conflict.
 * Roda só com IT_DATABASE_URL; apaga o que criou no fim.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "IT_DATABASE_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SyncApiIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("IT_DATABASE_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("IT_DATABASE_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("IT_DATABASE_PASSWORD"));
        registry.add("medicalfield.jwt-secret", () -> JwtTestTokens.SECRET);
        registry.add("medicalfield.sync.strategy", () -> "last-write-wins");
        registry.add("medicalfield.grpc-port", () -> "0");
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcClient jdbc;

    final HttpClient http = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();
    final List<UUID> createdPatients = new ArrayList<>();

    JsonNode call(String method, String path, String body, int expectedStatus) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + JwtTestTokens.valid("RES0001"))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).as(res.body()).isEqualTo(expectedStatus);
        return json.readTree(res.body());
    }

    JsonNode push(String sentAt, String... items) throws Exception {
        return call("POST", "/sync/push", "{\"sent_at\":\"%s\",\"items\":[%s]}".formatted(sentAt, String.join(",", items)),
                200);
    }

    static String now() {
        return OffsetDateTime.now(ZoneOffset.UTC).toString();
    }

    static String item(UUID command, String operation, String entity, UUID entityId, Integer baseVersion,
            String modifiedAt, String payload) {
        return """
                {"command_id":"%s","operation":"%s","entity":"%s","entity_id":"%s","base_version":%s,
                 "modified_at":"%s","payload":%s}
                """.formatted(command, operation, entity, entityId, baseVersion, modifiedAt, payload);
    }

    long count(String table, String column, UUID id) {
        return jdbc.sql("SELECT count(*) FROM clinical." + table + " WHERE " + column + " = ?").param(id)
                .query(Long.class).single();
    }

    static List<String> statuses(JsonNode response) {
        List<String> out = new ArrayList<>();
        response.get("results").forEach(r -> out.add(r.get("status").asString()));
        return out;
    }

    @Test
    void resendingTheSameBatchDoesNotDuplicate() throws Exception {
        UUID patient = UUID.randomUUID();
        UUID record = UUID.randomUUID();
        UUID encounter = UUID.randomUUID();
        createdPatients.add(patient);
        String medicationId = call("GET", "/medicamento", null, 200).get(0).get("id").asString();
        String t = now();

        // Fora de ordem de propósito: o servidor reordena pessoa → prontuário → atendimento.
        String[] batch = {
            item(UUID.randomUUID(), "create", "encounter", encounter, null, t, """
                    {"patient_id":"%s","started_at":"%s","chief_complaint":"Queda de moto",
                     "triage_protocol":"manchester","triage_color":"orange",
                     "assessments":[{"id":"%s","measured_at":"%s","heart_rate":110,"spo2":95}],
                     "medication_administrations":[{"id":"%s","medication_id":"%s","administered_at":"%s",
                                                    "dose":1,"dose_unit":"mg","route":"intravenous"}]}
                    """.formatted(patient, t, UUID.randomUUID(), t, UUID.randomUUID(), medicationId, t)),
            item(UUID.randomUUID(), "create", "medical_record", record, null, t,
                    "{\"patient_id\":\"%s\",\"allergies\":[\"dipirona\"]}".formatted(patient)),
            item(UUID.randomUUID(), "create", "patient", patient, null, t,
                    "{\"name\":\"Paciente do Sync\",\"estimated_age\":50}"),
        };

        assertThat(statuses(push(now(), batch))).containsExactly("applied", "applied", "applied");
        assertThat(statuses(push(now(), batch))).containsExactly("duplicate", "duplicate", "duplicate");

        assertThat(count("patient", "id", patient)).isEqualTo(1);
        assertThat(count("medical_record", "patient_id", patient)).isEqualTo(1);
        assertThat(count("encounter", "patient_id", patient)).isEqualTo(1);
        assertThat(count("assessment", "encounter_id", encounter)).isEqualTo(1);
        assertThat(count("medication_administration", "encounter_id", encounter)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM clinical.processed_command WHERE entity_id IN (?, ?, ?)")
                .params(patient, record, encounter).query(Long.class).single()).isEqualTo(3);

        // Aparece nas listagens do portal (passo 15) e no pull do client.
        assertThat(call("GET", "/atendimento/" + patient, null, 200).get(0).get("professional_id").asString())
                .isEqualTo("RES0001");
        JsonNode pull = call("GET", "/sync/pull", null, 200);
        assertThat(pull.get("patients").toString()).contains(patient.toString());
        assertThat(pull.get("medical_records").toString()).contains(record.toString());
        assertThat(pull.get("medications").size()).isPositive();
    }

    @Test
    void conflictIsResolvedByTheStrategyAndRecorded() throws Exception {
        UUID patient = UUID.randomUUID();
        createdPatients.add(patient);
        OffsetDateTime base = OffsetDateTime.now(ZoneOffset.UTC).minusHours(1);

        push(now(), item(UUID.randomUUID(), "create", "patient", patient, null, base.toString(),
                "{\"name\":\"Conflito\",\"phone\":\"0001\"}"));

        // Dispositivo A atualiza a partir da versão 1: aplica, versão 2.
        JsonNode a = push(now(), item(UUID.randomUUID(), "update", "patient", patient, 1,
                base.plusMinutes(30).toString(), "{\"name\":\"Conflito\",\"phone\":\"A\"}"));
        assertThat(a.at("/results/0/status").asString()).isEqualTo("applied");
        assertThat(a.at("/results/0/server_version").asInt()).isEqualTo(2);

        // Dispositivo B também partiu da versão 1, com alteração mais antiga: servidor mantém.
        UUID olderCommand = UUID.randomUUID();
        JsonNode b = push(now(), item(olderCommand, "update", "patient", patient, 1,
                base.plusMinutes(10).toString(), "{\"name\":\"Conflito\",\"phone\":\"B\"}"));
        assertThat(b.at("/results/0/status").asString()).isEqualTo("conflict_resolved");
        assertThat(b.at("/results/0/outcome").asString()).isEqualTo("server_kept");

        // Dispositivo C partiu da versão 1, com alteração mais recente: vence.
        JsonNode c = push(now(), item(UUID.randomUUID(), "update", "patient", patient, 1,
                base.plusMinutes(50).toString(), "{\"name\":\"Conflito\",\"phone\":\"C\"}"));
        assertThat(c.at("/results/0/outcome").asString()).isEqualTo("client_applied");
        assertThat(c.at("/results/0/server_version").asInt()).isEqualTo(3);

        assertThat(jdbc.sql("SELECT phone FROM clinical.patient WHERE id = ?").param(patient).query(String.class)
                .single()).isEqualTo("C");
        List<Map<String, Object>> conflicts = jdbc.sql("""
                SELECT command_id, strategy, outcome, server_version, client_base_version
                FROM clinical.sync_conflict WHERE entity_id = ? ORDER BY id
                """).param(patient).query().listOfRows();
        assertThat(conflicts).hasSize(2);
        assertThat(conflicts.get(0)).containsEntry("command_id", olderCommand)
                .containsEntry("strategy", "last-write-wins").containsEntry("outcome", "server_kept")
                .containsEntry("server_version", 2).containsEntry("client_base_version", 1);
        assertThat(conflicts.get(1)).containsEntry("outcome", "client_applied");

        // Reenviar o comando do conflito não gera um segundo registro de conflito.
        JsonNode again = push(now(), item(olderCommand, "update", "patient", patient, 1,
                base.plusMinutes(10).toString(), "{\"name\":\"Conflito\",\"phone\":\"B\"}"));
        assertThat(again.at("/results/0/status").asString()).isEqualTo("duplicate");
        assertThat(jdbc.sql("SELECT count(*) FROM clinical.sync_conflict WHERE entity_id = ?").param(patient)
                .query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void pullIsIncrementalByServerCursor() throws Exception {
        JsonNode first = call("GET", "/sync/pull", null, 200);
        String cursor = first.get("cursor").asString();

        UUID patient = UUID.randomUUID();
        createdPatients.add(patient);
        push(now(), item(UUID.randomUUID(), "create", "patient", patient, null, now(), "{\"name\":\"Pull\"}"));

        JsonNode next = call("GET", "/sync/pull?since=" + java.net.URLEncoder.encode(cursor,
                java.nio.charset.StandardCharsets.UTF_8), null, 200);
        assertThat(next.get("patients").toString()).contains(patient.toString());
        assertThat(next.get("cursor").asString()).isNotEqualTo(cursor);
    }

    @AfterAll
    void cleanUp() {
        for (UUID patientId : createdPatients) {
            jdbc.sql("""
                    DELETE FROM clinical.processed_command WHERE entity_id = ?
                       OR entity_id IN (SELECT id FROM clinical.medical_record WHERE patient_id = ?)
                       OR entity_id IN (SELECT id FROM clinical.encounter WHERE patient_id = ?)
                    """).params(patientId, patientId, patientId).update();
            jdbc.sql("DELETE FROM clinical.sync_conflict WHERE entity_id = ?").param(patientId).update();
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
