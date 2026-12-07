package br.univates.medicalfield.clinical.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import br.univates.medicalfield.clinical.domain.Medication;

/** clinical.medication: só leitura (os medicamentos entram direto no banco). */
@Repository
public class MedicationRepository {

    private static final String SELECT =
            "SELECT id, name, active_ingredient, presentation, default_route, active FROM clinical.medication";

    private final JdbcClient jdbc;

    public MedicationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Medication> findAllActive() {
        return jdbc.sql(SELECT + " WHERE active ORDER BY name, presentation").query(MedicationRepository::map).list();
    }

    /**
     * Inseridos ou alterados depois de {@code since}, ativos ou não (o client precisa
     * saber de um medicamento desativado); null traz todos. O server_updated_at tem
     * DEFAULT now(), então o INSERT manual do passo 9 do roteiro aparece aqui.
     */
    public List<Medication> findChangedSince(OffsetDateTime since) {
        if (since == null) {
            return jdbc.sql(SELECT + " ORDER BY server_updated_at, id").query(MedicationRepository::map).list();
        }
        return jdbc.sql(SELECT + " WHERE server_updated_at > ? ORDER BY server_updated_at, id").param(since)
                .query(MedicationRepository::map).list();
    }

    /** Quais dos ids existem (ativos ou não: um atendimento antigo pode citar um inativo). */
    public Set<UUID> findExistingIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT id FROM clinical.medication WHERE id IN (:ids)")
                .param("ids", ids).query(UUID.class).list());
    }

    private static Medication map(ResultSet rs, int row) throws SQLException {
        return new Medication(Rows.uuid(rs, "id"), rs.getString("name"), rs.getString("active_ingredient"),
                rs.getString("presentation"), rs.getString("default_route"), rs.getBoolean("active"));
    }
}
