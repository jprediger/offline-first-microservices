package br.univates.medicalfield.clinical;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import br.univates.medicalfield.clinical.security.JwtTestTokens;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O /v3/api-docs lido pelo Scalar do gateway descreve a API como ela responde.
 * Não precisa de banco: o pool só conecta no primeiro uso.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "medicalfield.jwt-secret=" + JwtTestTokens.SECRET)
class OpenApiDocsTest {

    @Value("${local.server.port}")
    int port;

    JsonNode spec() throws Exception {
        HttpResponse<String> res = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).as("/v3/api-docs é público").isEqualTo(200);
        return JsonMapper.builder().build().readTree(res.body());
    }

    @Test
    void pointsToGatewayWithBearerAuth() throws Exception {
        JsonNode spec = spec();
        assertThat(spec.at("/servers/0/url").asString()).isEqualTo("/");
        assertThat(spec.at("/components/securitySchemes/bearerAuth/scheme").asString()).isEqualTo("bearer");
        assertThat(spec.at("/security/0").has("bearerAuth")).isTrue();
    }

    @Test
    void everyOperationHasSuccessAndOnlyHealthIsPublic() throws Exception {
        JsonNode paths = spec().get("paths");
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, JsonNode> path : paths.properties()) {
            for (Map.Entry<String, JsonNode> op : path.getValue().properties()) {
                String name = op.getKey().toUpperCase() + " " + path.getKey();
                JsonNode responses = op.getValue().get("responses");
                if (!responses.has("200") && !responses.has("201")) {
                    problems.add(name + ": sem resposta 2xx");
                }
                boolean isPublic = op.getValue().has("security") && op.getValue().get("security").isEmpty();
                if (isPublic != path.getKey().equals("/health")) {
                    problems.add(name + ": security errado");
                }
                if (!isPublic && !responses.has("401")) {
                    problems.add(name + ": sem 401");
                }
            }
        }
        assertThat(problems).isEmpty();
        assertThat(paths.has("/v3/api-docs")).isFalse();
    }

    /** Os DTOs usam snake_case no JSON; o spec precisa mostrar o mesmo nome. */
    @Test
    void schemasUseSnakeCase() throws Exception {
        JsonNode schemas = spec().at("/components/schemas");
        assertThat(schemas.at("/NewPatient/properties").has("birth_date")).isTrue();
        assertThat(schemas.at("/NewPatient/properties").has("birthDate")).isFalse();
        assertThat(schemas.at("/Encounter/properties").has("patient_id")).isTrue();
    }
}
