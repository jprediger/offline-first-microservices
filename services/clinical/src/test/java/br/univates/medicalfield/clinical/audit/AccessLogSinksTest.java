package br.univates.medicalfield.clinical.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class AccessLogSinksTest {

    static AccessLogEntry sample(String professionalId) {
        return new AccessLogEntry(Instant.parse("2026-11-29T17:00:00.123456Z"), "clinical", "server",
                "10.0.0.15", professionalId, "POST", "/atendimento", 201, 42, "req-1");
    }

    @Test
    void stdoutLineFollowsContract() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new StdoutAccessLogSink(new PrintStream(out, true, StandardCharsets.UTF_8)).write(sample(null));

        String line = out.toString(StandardCharsets.UTF_8);
        assertThat(line).endsWith("\n").doesNotContain("\n\n");
        @SuppressWarnings("unchecked")
        Map<String, Object> json = JsonMapper.builder().build().readValue(line, Map.class);
        assertThat(json).containsOnlyKeys("timestamp", "service", "source", "ip", "professional_id", "method",
                "route", "status", "duration_ms", "request_id");
        assertThat(json.get("timestamp")).isEqualTo("2026-11-29T17:00:00.123Z");
        assertThat(json.get("professional_id")).isNull();
        assertThat(json.get("status")).isEqualTo(201);
        assertThat(json.get("duration_ms")).isEqualTo(42);
        assertThat(line).startsWith("{\"timestamp\"");
    }

    @Test
    void compositeWritesToAllAndSurvivesFailingSink() {
        List<AccessLogEntry> got = new CopyOnWriteArrayList<>();
        AccessLogSink failing = e -> { throw new IllegalStateException("boom"); };
        new CompositeAccessLogSink(List.of(failing, got::add)).write(sample("CRM12345"));
        assertThat(got).hasSize(1);
    }

    @Test
    void asyncDelegatesInBackgroundAndDrainsOnClose() {
        List<AccessLogEntry> got = new CopyOnWriteArrayList<>();
        AsyncAccessLogSink sink = new AsyncAccessLogSink(got::add, 16);
        sink.write(sample("CRM12345"));
        sink.write(sample(null));
        sink.close();
        assertThat(got).hasSize(2);
    }

    @Test
    void asyncNeverBlocksAndDropsWhenFull() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger written = new AtomicInteger();
        AsyncAccessLogSink sink = new AsyncAccessLogSink(e -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            written.incrementAndGet();
        }, 1);

        long start = System.nanoTime();
        for (int i = 0; i < 10; i++) {
            sink.write(sample(null));
        }
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1000);

        release.countDown();
        sink.close();
        assertThat(sink.dropped()).isPositive();
        assertThat(written.get() + sink.dropped()).isEqualTo(10);
    }

    @Test
    void asyncSwallowsDelegateErrors() {
        AsyncAccessLogSink sink = new AsyncAccessLogSink(e -> { throw new IllegalStateException("db down"); }, 4);
        sink.write(sample(null));
        sink.close(); // não pode lançar
    }

    @Test
    void writeAfterCloseIsIgnored() {
        List<AccessLogEntry> got = new CopyOnWriteArrayList<>();
        AsyncAccessLogSink sink = new AsyncAccessLogSink(got::add, 4);
        sink.close();
        sink.write(sample(null));
        assertThat(got).isEmpty();
    }
}
