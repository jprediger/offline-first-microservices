package br.univates.medicalfield.clinical.security;

/**
 * Profissional autenticado pelo JWT. O JwtFilter grava como atributo da requisição;
 * o AccessLogFilter lê na volta da cadeia e os controllers recebem via @RequestAttribute.
 *
 * @param registration     claim "sub": CRM12345, COREN54321, RES0001
 * @param role             physician, nurse, rescuer ou admin
 * @param name             nome para exibição
 * @param registrationType crm, coren, rescuer ou staff
 */
public record AuthenticatedProfessional(String registration, String role, String name, String registrationType) {

    /** Nome do atributo da requisição. */
    public static final String ATTRIBUTE = "medicalfield.professional";
}
