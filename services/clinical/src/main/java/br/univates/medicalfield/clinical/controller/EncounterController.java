package br.univates.medicalfield.clinical.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.config.OpenApiConfig;
import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.EncounterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "atendimento", description = "Atendimentos de campo, com avaliações e medicações administradas. "
        + "São imutáveis: uma correção é um atendimento novo com corrects_id apontando para o anterior.")
public class EncounterController {

    private final EncounterService encounters;

    public EncounterController(EncounterService encounters) {
        this.encounters = encounters;
    }

    /** Todos os atendimentos, do mais recente ao mais antigo (listagem do portal). */
    @Operation(summary = "Lista todos os atendimentos", description = "Do mais recente ao mais antigo (listagem do portal admin).")
    @GetMapping("/atendimento")
    public List<Encounter> listAll() {
        return encounters.listAll();
    }

    /** {id} é o id da pessoa: lista os atendimentos dela. */
    @Operation(summary = "Lista os atendimentos de uma pessoa")
    @ApiResponse(responseCode = "200", description = "Atendimentos da pessoa, do mais recente ao mais antigo")
    @ApiResponse(responseCode = "400", ref = OpenApiConfig.BAD_REQUEST)
    @ApiResponse(responseCode = "404", ref = OpenApiConfig.NOT_FOUND)
    @GetMapping("/atendimento/{id}")
    public List<Encounter> listByPatient(
            @Parameter(description = "Id da pessoa (não do atendimento)") @PathVariable("id") UUID patientId) {
        return encounters.listByPatient(patientId);
    }

    @Operation(summary = "Registra um atendimento", description = """
            Grava o atendimento, as avaliações e as medicações administradas na mesma transação. \
            O id é opcional: o client offline manda o UUID que gerou; sem id, o servidor gera.""")
    @ApiResponse(responseCode = "400", ref = OpenApiConfig.BAD_REQUEST)
    @ApiResponse(responseCode = "409", ref = OpenApiConfig.CONFLICT)
    @ApiResponse(responseCode = "422", ref = OpenApiConfig.UNPROCESSABLE)
    @PostMapping("/atendimento")
    @ResponseStatus(HttpStatus.CREATED)
    public Encounter create(@RequestBody NewEncounter body,
            @Parameter(hidden = true) @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return encounters.create(body, professional.registration());
    }
}
