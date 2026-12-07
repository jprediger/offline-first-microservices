package br.univates.medicalfield.clinical.repository;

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

    private final JdbcClient jdbc;

    public MedicationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Medication> findAllActive() {
        return jdbc.sql("""
                SELECT id, name, active_ingredient, presentation, default_route
                FROM clinical.medication WHERE active ORDER BY name, presentation
                """)
                .query((rs, row) -> new Medication(Rows.uuid(rs, "id"), rs.getString("name"),
                        rs.getString("active_ingredient"), rs.getString("presentation"), rs.getString("default_route")))
                .list();
    }

    /** Quais dos ids existem (ativos ou não: um atendimento antigo pode citar um inativo). */
    public Set<UUID> findExistingIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT id FROM clinical.medication WHERE id IN (:ids)")
                .param("ids", ids).query(UUID.class).list());
    }
}
