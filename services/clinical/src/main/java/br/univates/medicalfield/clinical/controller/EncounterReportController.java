package br.univates.medicalfield.clinical.controller;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.config.OpenApiConfig;
import br.univates.medicalfield.clinical.domain.EncounterReport;
import br.univates.medicalfield.clinical.service.EncounterReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Rota interna, chamada pelo document pela rede do compose (http://clinical:8080).
 * O gateway não encaminha /interno, então ela não fica exposta para fora.
 */
@RestController
@Tag(name = "interno", description = "Rotas usadas só entre serviços. O gateway não as expõe.")
public class EncounterReportController {

    private final EncounterReportService reports;

    public EncounterReportController(EncounterReportService reports) {
        this.reports = reports;
    }

    @Operation(summary = "Dados da ficha de um atendimento", description = """
            Atendimento (com avaliações e medicações), pessoa e prontuário, para o document gerar a ficha em PDF. \
            Uso interno: o gateway não encaminha /interno; o document chama http://clinical:8080 repassando o \
            token e o X-Request-ID da requisição original.""")
    @ApiResponse(responseCode = "200", description = "Dados da ficha; medical_record ausente se a pessoa não tem prontuário")
    @ApiResponse(responseCode = "400", ref = OpenApiConfig.BAD_REQUEST)
    @ApiResponse(responseCode = "404", ref = OpenApiConfig.NOT_FOUND)
    @GetMapping("/interno/ficha/{id}")
    public EncounterReport get(@Parameter(description = "Id do atendimento") @PathVariable("id") UUID encounterId) {
        return reports.get(encounterId);
    }
}
