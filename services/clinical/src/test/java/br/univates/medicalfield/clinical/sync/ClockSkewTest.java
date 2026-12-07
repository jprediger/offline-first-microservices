package br.univates.medicalfield.clinical.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;

/** Correção do relógio do dispositivo pelo sent_at do lote (docs/padroes-de-projeto.md §3.3). */
class ClockSkewTest {

    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-07T13:00:00Z");

    @Test
    void deviceAheadIsShiftedBack() {
        // Tablet 2 h adiantado: enviou às 15:00 no relógio dele, o servidor recebeu às 13:00.
        ClockSkew skew = ClockSkew.between(NOW.plusHours(2), NOW);
        assertThat(skew.offset()).isEqualTo(Duration.ofHours(-2));
        assertThat(skew.correct(NOW.plusHours(1))).isEqualTo(NOW.minusHours(1));
    }

    @Test
    void deviceBehindIsShiftedForward() {
        ClockSkew skew = ClockSkew.between(NOW.minusMinutes(30), NOW);
        assertThat(skew.correct(NOW.minusHours(1))).isEqualTo(NOW.minusMinutes(30));
    }

    @Test
    void correctedTimeNeverPassesServerNow() {
        // Alteração "depois" do envio (relógio mexido no meio do offline): limitada a now.
        ClockSkew skew = ClockSkew.between(NOW, NOW);
        assertThat(skew.correct(NOW.plusYears(4))).isEqualTo(NOW);
    }

    @Test
    void offsetInMillisForTheConflictTable() {
        assertThat(ClockSkew.between(NOW.minusSeconds(3), NOW).offsetMillis()).isEqualTo(3000);
    }

    @Test
    void missingClientTimeFallsBackToServerNow() {
        assertThat(ClockSkew.between(NOW, NOW).correct(null)).isEqualTo(NOW);
    }
}
