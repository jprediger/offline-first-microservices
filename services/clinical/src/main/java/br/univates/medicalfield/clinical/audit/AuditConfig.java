package br.univates.medicalfield.clinical.audit;

import java.util.List;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Destinos do log de acesso: stdout (síncrono) + audit.access_log (assíncrono). */
@Configuration(proxyBeanMethods = false)
public class AuditConfig {

    private static final int QUEUE_CAPACITY = 1024;
    private static final int INSERT_TIMEOUT_SECONDS = 3;

    @Bean(destroyMethod = "close")
    AsyncAccessLogSink databaseAccessLogSink(DataSource dataSource) {
        // Timeout próprio: um banco travado não prende a thread da fila para sempre.
        JdbcTemplate template = new JdbcTemplate(dataSource);
        template.setQueryTimeout(INSERT_TIMEOUT_SECONDS);
        return new AsyncAccessLogSink(new JdbcAccessLogSink(JdbcClient.create(template)), QUEUE_CAPACITY);
    }

    /** @Primary: o AsyncAccessLogSink também é um AccessLogSink, e quem injeta quer o composto. */
    @Bean
    @Primary
    CompositeAccessLogSink accessLogSink(AsyncAccessLogSink databaseAccessLogSink) {
        return new CompositeAccessLogSink(List.of(new StdoutAccessLogSink(System.out), databaseAccessLogSink));
    }
}
