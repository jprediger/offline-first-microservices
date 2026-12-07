package br.univates.medicalfield.clinical.audit;

import java.time.Instant;

/**
 * Uma linha do log de acesso, no formato do contrato (docs/log-contract.md).
 * Nunca leva corpo de requisição nem dado de paciente (LGPD).
 *
 * @param professionalId null quando a requisição não foi autenticada
 * @param route          caminho sem a query string
 */
public record AccessLogEntry(
        Instant timestamp,
        String service,
        String source,
        String ip,
        String professionalId,
        String method,
        String route,
        int status,
        long durationMs,
        String requestId) {

    public static final String SOURCE_SERVER = "server";
    public static final String SOURCE_CLIENT = "client";
}
