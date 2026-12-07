package br.univates.medicalfield.clinical.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Tudo o que a ficha de atendimento (PDF) mostra: o atendimento com avaliações e
 * medicações, a identificação completa da pessoa (o e-mail é o destino padrão da
 * ficha) e o prontuário, se ela tiver.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EncounterReport(Encounter encounter, Patient patient, MedicalRecord medicalRecord) {
}
