package br.univates.medicalfield.clinical.audit;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Grava em vários destinos; a falha de um não impede os outros. */
public class CompositeAccessLogSink implements AccessLogSink {

    private static final Logger log = LoggerFactory.getLogger(CompositeAccessLogSink.class);

    private final List<AccessLogSink> sinks;

    public CompositeAccessLogSink(List<AccessLogSink> sinks) {
        this.sinks = List.copyOf(sinks);
    }

    @Override
    public void write(AccessLogEntry entry) {
        for (AccessLogSink sink : sinks) {
            try {
                sink.write(entry);
            } catch (RuntimeException e) {
                log.warn("access log não gravado: {}", e.toString());
            }
        }
    }
}
