package br.univates.medicalfield.clinical.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.config.OpenApiConfig;
import br.univates.medicalfield.clinical.domain.NewPatient;
import br.univates.medicalfield.clinical.domain.Patient;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.PatientService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "pessoa", description = "Pessoas atendidas. Vítima sem identificação: name = \"Não identificado\" "
        + "e estimated_age no lugar de birth_date.")
public class PatientController {

    private final PatientService patients;

    public PatientController(PatientService patients) {
        this.patients = patients;
    }

    @Operation(summary = "Cadastra uma pessoa",
            description = "O id é opcional: o client offline manda o UUID que gerou; sem id, o servidor gera. "
                    + "Responde 409 só se já existe uma pessoa com este id (reenvio); 422 se o CPF ou o CNS "
                    + "já é de outra pessoa.")
    @ApiResponse(responseCode = "400", ref = OpenApiConfig.BAD_REQUEST)
    @ApiResponse(responseCode = "409", ref = OpenApiConfig.CONFLICT)
    @ApiResponse(responseCode = "422", ref = OpenApiConfig.UNPROCESSABLE)
    @PostMapping("/pessoa")
    @ResponseStatus(HttpStatus.CREATED)
    public Patient create(@RequestBody NewPatient body,
            @Parameter(hidden = true) @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return patients.create(body, professional.registration());
    }
}
