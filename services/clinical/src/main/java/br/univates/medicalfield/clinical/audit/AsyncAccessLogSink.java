package br.univates.medicalfield.clinical.audit;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Roda o sink do banco numa thread própria, com fila limitada: a requisição só
 * enfileira e nunca espera o INSERT. Com a fila cheia, descarta (best-effort);
 * a cópia no stdout continua valendo. Mesma ideia do PostgresSink do auth.
 */
public class AsyncAccessLogSink implements AccessLogSink, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AsyncAccessLogSink.class);

    private final AccessLogSink delegate;
    private final ThreadPoolExecutor executor;
    private final AtomicLong dropped = new AtomicLong();

    public AsyncAccessLogSink(AccessLogSink delegate, int capacity) {
        this.delegate = delegate;
        this.executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(capacity),
                r -> {
                    Thread t = new Thread(r, "access-log-writer");
                    t.setDaemon(true);
                    return t;
                });
    }

    @Override
    public void write(AccessLogEntry entry) {
        try {
            executor.execute(() -> {
                try {
                    delegate.write(entry);
                } catch (RuntimeException e) {
                    log.warn("access log não gravado no banco: {}", e.toString());
                }
            });
        } catch (RejectedExecutionException e) {
            // Fila cheia ou sink fechado.
            if (!executor.isShutdown()) {
                dropped.incrementAndGet();
                log.warn("fila do access log cheia: entrada descartada");
            }
        }
    }

    /** Quantas entradas foram descartadas por fila cheia. */
    public long dropped() {
        return dropped.get();
    }

    /** Para de aceitar entradas e espera a fila esvaziar (até 10 s). */
    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                log.warn("fila do access log não esvaziou no shutdown");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
