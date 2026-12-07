package br.univates.medicalfield.clinical.audit;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.jdbc.core.simple.JdbcClient;

/** INSERT em audit.access_log. Síncrono: em produção roda dentro do AsyncAccessLogSink. */
public class JdbcAccessLogSink implements AccessLogSink {

    private final JdbcClient jdbc;

    public JdbcAccessLogSink(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void write(AccessLogEntry e) {
        jdbc.sql("""
                INSERT INTO audit.access_log
                    ("timestamp", service, source, ip, professional_id, method, route, status, duration_ms, request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(OffsetDateTime.ofInstant(e.timestamp().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC),
                        e.service(), e.source(), e.ip(), e.professionalId(), e.method(), e.route(),
                        e.status(), e.durationMs(), e.requestId())
                .update();
    }
}
