package br.univates.medicalfield.clinical.audit;

import java.io.PrintStream;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/** Uma linha JSON por requisição no stdout, para docker compose logs -f. */
public class StdoutAccessLogSink implements AccessLogSink {

    /** ISO 8601 em UTC com milissegundos: 2026-11-29T17:00:00.000Z. */
    static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);

    private final PrintStream out;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public StdoutAccessLogSink(PrintStream out) {
        this.out = out;
    }

    @Override
    public void write(AccessLogEntry e) {
        // LinkedHashMap: ordem dos campos igual à do contrato, e null explícito.
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("timestamp", TIMESTAMP.format(e.timestamp()));
        json.put("service", e.service());
        json.put("source", e.source());
        json.put("ip", e.ip());
        json.put("professional_id", e.professionalId());
        json.put("method", e.method());
        json.put("route", e.route());
        json.put("status", e.status());
        json.put("duration_ms", e.durationMs());
        json.put("request_id", e.requestId());
        out.println(mapper.writeValueAsString(json));
    }
}
