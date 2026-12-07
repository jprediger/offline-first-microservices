package br.univates.medicalfield.clinical.config;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;

import br.univates.medicalfield.clinical.filter.JwtFilter;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;

/**
 * OpenAPI do clinical (servido em /v3/api-docs e lido pelo Scalar do gateway em /docs).
 *
 * As rotas e os schemas saem do código; aqui ficam o que é comum a todas: o servidor
 * (o gateway), o esquema bearerAuth e as respostas de erro no formato {"error": ...}.
 * As respostas reutilizáveis são referenciadas nos controllers com
 * {@code @ApiResponse(ref = OpenApiConfig.NOT_FOUND)} etc.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    public static final String BEARER = "bearerAuth";

    public static final String BAD_REQUEST = "#/components/responses/BadRequest";
    public static final String NOT_FOUND = "#/components/responses/NotFound";
    public static final String CONFLICT = "#/components/responses/Conflict";
    public static final String UNPROCESSABLE = "#/components/responses/Unprocessable";
    private static final String UNAUTHORIZED = "#/components/responses/Unauthorized";

    @Bean
    OpenAPI clinicalOpenApi() {
        Schema<?> error = new ObjectSchema()
                .addProperty("error", new StringSchema().description("Mensagem genérica do erro"))
                .addProperty("details", new ArraySchema().items(new StringSchema())
                        .description("Só na validação (400): um item por campo, ex.: \"cpf: must have 11 digits\""))
                .addRequiredItem("error");

        return new OpenAPI()
                .info(new Info()
                        .title("clinical")
                        .version("0.1.0")
                        .description("""
                                Domínio clínico do MedicalField: pessoas, prontuários, atendimentos \
                                e medicamentos. Todas as rotas, menos `/health`, exigem o JWT emitido \
                                por `POST /auth/login` (serviço auth) no header `Authorization: Bearer <token>`."""))
                // Relativo: o "Testar" do Scalar chama o próprio gateway, seja qual for a porta.
                .servers(List.of(new Server().url("/").description("API Gateway")))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Token de `POST /auth/login`, sem o prefixo Bearer"))
                        .addSchemas("Error", error)
                        .addResponses("BadRequest", errorResponse("Corpo, JSON ou parâmetro inválido"))
                        .addResponses("Unauthorized", errorResponse("Token ausente, inválido ou expirado"))
                        .addResponses("NotFound", errorResponse("Recurso não encontrado"))
                        .addResponses("Conflict", errorResponse("Já existe um registro com este id (reenvio idempotente: o client trata como concluído)"))
                        .addResponses("Unprocessable", errorResponse("Referência inválida (pessoa, medicamento ou correção inexistente) "
                                + "ou dado único de outro registro (cpf, cns, pessoa que já tem prontuário)")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    /**
     * Schemas em snake_case, como o JSON real. O swagger-core lê os records com o Jackson 2
     * e não enxerga o {@code @JsonNaming} do Jackson 3 (tools.jackson) usado nos DTOs;
     * sem isto o spec mostraria birthDate em vez de birth_date. Vale para todos os DTOs,
     * que seguem a convenção snake_case da API.
     */
    @Bean
    ModelResolver snakeCaseModelResolver() {
        return new ModelResolver(Json.mapper().copy().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE));
    }

    /** Rotas públicas ficam sem segurança; as demais ganham a resposta 401. */
    @Bean
    OpenApiCustomizer publicRoutesAndUnauthorized() {
        return api -> api.getPaths().forEach((path, item) -> item.readOperations().forEach(op -> {
            if (JwtFilter.PUBLIC_PATHS.contains(path)) {
                op.setSecurity(List.of());
            } else {
                op.getResponses().addApiResponse("401", new ApiResponse().$ref(UNAUTHORIZED));
            }
        }));
    }

    private static ApiResponse errorResponse(String description) {
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json",
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/Error"))));
    }
}
