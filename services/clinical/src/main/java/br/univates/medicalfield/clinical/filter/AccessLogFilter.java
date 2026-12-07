package br.univates.medicalfield.clinical.filter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import br.univates.medicalfield.clinical.audit.AccessLogEntry;
import br.univates.medicalfield.clinical.audit.AccessLogSink;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Elo de auditoria. Fica antes do JwtFilter para os 401 também entrarem no log:
 * deixa a requisição seguir e, no finally, lê o profissional que o JwtFilter
 * gravou na requisição (null se não autenticou) e grava a entrada.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AccessLogFilter extends OncePerRequestFilter {

    private final String service;
    private final AccessLogSink sink;
    private final Clock clock;

    @Autowired
    public AccessLogFilter(AccessLogSink accessLogSink, Clock clock) {
        this("clinical", accessLogSink, clock);
    }

    AccessLogFilter(String service, AccessLogSink sink, Clock clock) {
        this.service = service;
        this.sink = sink;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Instant start = clock.instant();
        long startNanos = System.nanoTime();
        boolean failed = true;
        try {
            chain.doFilter(req, res);
            failed = false;
        } finally {
            // Exceção que escapou da rota vira 500 no Tomcat, se a resposta ainda não
            // tinha saído; senão vale o status que o cliente recebeu.
            int status = failed && !res.isCommitted() ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : res.getStatus();
            AuthenticatedProfessional professional =
                    (AuthenticatedProfessional) req.getAttribute(AuthenticatedProfessional.ATTRIBUTE);
            sink.write(new AccessLogEntry(
                    start,
                    service,
                    AccessLogEntry.SOURCE_SERVER,
                    ClientIp.of(req),
                    professional == null ? null : professional.registration(),
                    req.getMethod(),
                    UrlPathHelper.defaultInstance.getPathWithinApplication(req), // decodificado, como no Go e no Python
                    status,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos),
                    (String) req.getAttribute(RequestIdFilter.ATTRIBUTE)));
        }
    }
}
