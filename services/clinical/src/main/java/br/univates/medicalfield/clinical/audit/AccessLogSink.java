package br.univates.medicalfield.clinical.audit;

/**
 * Destino do log de acesso. Best-effort: quem chama não espera erro, e uma falha
 * aqui não pode mudar a resposta da requisição.
 */
@FunctionalInterface
public interface AccessLogSink {

    void write(AccessLogEntry entry);
}
