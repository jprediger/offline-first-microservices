package br.univates.medicalfield.clinical.filter;

import java.time.Clock;

import br.univates.medicalfield.clinical.audit.AccessLogSink;

/** Acesso ao construtor de teste do AccessLogFilter (package-private) a partir de outros pacotes. */
public final class FilterTestSupport {

    private FilterTestSupport() {
    }

    public static AccessLogFilter accessLog(AccessLogSink sink, Clock clock) {
        return new AccessLogFilter("clinical", sink, clock);
    }
}
