package br.univates.medicalfield.clinical.sync.strategy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Um teste por regra de cada estratégia (docs/padroes-de-projeto.md §3.4). */
class ConflictResolutionStrategiesTest {

    static final OffsetDateTime T0 = OffsetDateTime.parse("2026-12-07T13:00:00Z");

    record Change(int version, OffsetDateTime modifiedAt, String modifiedBy) implements Syncable {
    }

    @Nested
    class LastWriteWins {

        final ConflictResolutionStrategy strategy = new LastWriteWinsStrategy();

        @Test
        void name() {
            assertThat(strategy.name()).isEqualTo("last-write-wins");
        }

        @Test
        void clientNewerWins() {
            assertThat(strategy.resolve(new Change(2, T0, "RES0001"), new Change(1, T0.plusSeconds(1), "RES0002")))
                    .isEqualTo(Outcome.CLIENT_APPLIED);
        }

        @Test
        void serverNewerIsKept() {
            assertThat(strategy.resolve(new Change(2, T0, "RES0001"), new Change(1, T0.minusSeconds(1), "RES0002")))
                    .isEqualTo(Outcome.SERVER_KEPT);
        }

        @Test
        void tieIsBrokenByProfessionalDeterministically() {
            // Mesmo instante: vence o maior registro, nos dois sentidos da comparação.
            assertThat(strategy.resolve(new Change(2, T0, "RES0001"), new Change(1, T0, "RES0002")))
                    .isEqualTo(Outcome.CLIENT_APPLIED);
            assertThat(strategy.resolve(new Change(2, T0, "RES0002"), new Change(1, T0, "RES0001")))
                    .isEqualTo(Outcome.SERVER_KEPT);
        }

        @Test
        void fullTieKeepsServer() {
            assertThat(strategy.resolve(new Change(2, T0, "RES0001"), new Change(1, T0, "RES0001")))
                    .isEqualTo(Outcome.SERVER_KEPT);
        }

        @Test
        void comparesInstantsNotOffsets() {
            // 10:00-03:00 == 13:00Z: empate no instante, desempate pelo registro.
            OffsetDateTime sameInstant = OffsetDateTime.parse("2026-12-07T10:00:00-03:00");
            assertThat(strategy.resolve(new Change(2, T0, "RES0001"), new Change(1, sameInstant, "RES0001")))
                    .isEqualTo(Outcome.SERVER_KEPT);
        }
    }

    @Nested
    class ServerWins {

        final ConflictResolutionStrategy strategy = new ServerWinsStrategy();

        @Test
        void alwaysKeepsServer() {
            assertThat(strategy.name()).isEqualTo("server-wins");
            assertThat(strategy.resolve(new Change(2, T0, "RES0001"), new Change(1, T0.plusDays(1), "RES0002")))
                    .isEqualTo(Outcome.SERVER_KEPT);
        }
    }

    @Nested
    class Selection {

        final List<ConflictResolutionStrategy> all = List.of(new LastWriteWinsStrategy(), new ServerWinsStrategy());

        @Test
        void picksByName() {
            assertThat(ConflictStrategies.select(all, "server-wins")).isInstanceOf(ServerWinsStrategy.class);
            assertThat(ConflictStrategies.select(all, " last-write-wins ")).isInstanceOf(LastWriteWinsStrategy.class);
        }

        @Test
        void unknownNameFailsAtStartup() {
            assertThatThrownBy(() -> ConflictStrategies.select(all, "merge-everything"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("merge-everything")
                    .hasMessageContaining("last-write-wins");
        }
    }
}
