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
import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.NewMedicalRecord;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.service.MedicalRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "prontuario", description = "Prontuário da pessoa (um por pessoa): tipo sanguíneo, alergias, "
        + "comorbidades e medicações de uso contínuo.")
public class MedicalRecordController {

    private final MedicalRecordService records;

    public MedicalRecordController(MedicalRecordService records) {
        this.records = records;
    }

    @Operation(summary = "Lista os prontuários")
    @GetMapping("/prontuario")
    public List<MedicalRecord> list() {
        return records.list();
    }

    /** {id} é o id da pessoa (um prontuário por pessoa). */
    @Operation(summary = "Busca o prontuário de uma pessoa")
    @ApiResponse(responseCode = "200", description = "O prontuário da pessoa")
    @ApiResponse(responseCode = "400", ref = OpenApiConfig.BAD_REQUEST)
    @ApiResponse(responseCode = "404", ref = OpenApiConfig.NOT_FOUND)
    @GetMapping("/prontuario/{id}")
    public MedicalRecord getByPatient(
            @Parameter(description = "Id da pessoa (não do prontuário)") @PathVariable("id") UUID patientId) {
        return records.getByPatient(patientId);
    }

    @Operation(summary = "Cria o prontuário de uma pessoa", description = """
            O id é opcional: o client offline manda o UUID que gerou; sem id, o servidor gera. \
            Responde 409 só se já existe um prontuário com este id (reenvio); 422 se a pessoa não existe \
            ou já tem outro prontuário.""")
    @ApiResponse(responseCode = "400", ref = OpenApiConfig.BAD_REQUEST)
    @ApiResponse(responseCode = "409", ref = OpenApiConfig.CONFLICT)
    @ApiResponse(responseCode = "422", ref = OpenApiConfig.UNPROCESSABLE)
    @PostMapping("/prontuario")
    @ResponseStatus(HttpStatus.CREATED)
    public MedicalRecord create(@RequestBody NewMedicalRecord body,
            @Parameter(hidden = true) @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return records.create(body, professional.registration());
    }
}
