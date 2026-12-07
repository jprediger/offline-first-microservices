package br.univates.medicalfield.clinical.repository;

import static br.univates.medicalfield.clinical.repository.Rows.integer;
import static br.univates.medicalfield.clinical.repository.Rows.time;
import static br.univates.medicalfield.clinical.repository.Rows.uuid;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import br.univates.medicalfield.clinical.domain.Patient;

/** clinical.patient. */
@Repository
public class PatientRepository {

    private static final String SELECT = """
            SELECT id, name, birth_date, estimated_age, sex, cpf, cns, phone, email,
                   emergency_contact_name, emergency_contact_phone,
                   version, modified_at, modified_by, created_at, created_by
            FROM clinical.patient
            """;

    private final JdbcClient jdbc;

    public PatientRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.patient WHERE id = ?)").param(id)
                .query(Boolean.class).single();
    }

    public Optional<Integer> findVersion(UUID id) {
        return jdbc.sql("SELECT version FROM clinical.patient WHERE id = ?").param(id).query(Integer.class).optional();
    }

    public Optional<Patient> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(PatientRepository::map).optional();
    }

    /** Lê e trava a linha até o fim da transação: dois pushes não atualizam a mesma versão. */
    public Optional<Patient> findByIdForUpdate(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ? FOR UPDATE").param(id).query(PatientRepository::map).optional();
    }

    /** Alterados depois de {@code since} (pull incremental); null traz todos. */
    public List<Patient> findChangedSince(OffsetDateTime since) {
        if (since == null) {
            return jdbc.sql(SELECT + " ORDER BY server_updated_at, id").query(PatientRepository::map).list();
        }
        return jdbc.sql(SELECT + " WHERE server_updated_at > ? ORDER BY server_updated_at, id").param(since)
                .query(PatientRepository::map).list();
    }

    public void insert(Patient p) {
        insert(p, null);
    }

    /** @param clientModifiedAt horário original do dispositivo (auditoria do sync); null fora do sync */
    public void insert(Patient p, OffsetDateTime clientModifiedAt) {
        jdbc.sql("""
                INSERT INTO clinical.patient
                    (id, name, birth_date, estimated_age, sex, cpf, cns, phone, email,
                     emergency_contact_name, emergency_contact_phone,
                     version, modified_at, client_modified_at, modified_by, created_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(p.id(), p.name(), p.birthDate(), p.estimatedAge(), p.sex(), p.cpf(), p.cns(), p.phone(),
                        p.email(), p.emergencyContactName(), p.emergencyContactPhone(),
                        p.version(), p.modifiedAt(), clientModifiedAt, p.modifiedBy(), p.createdAt(), p.createdBy())
                .update();
    }

    /** Substitui os campos editáveis e a versão. created_* não mudam. */
    public void update(Patient p, OffsetDateTime clientModifiedAt) {
        jdbc.sql("""
                UPDATE clinical.patient SET
                    name = ?, birth_date = ?, estimated_age = ?, sex = ?, cpf = ?, cns = ?, phone = ?, email = ?,
                    emergency_contact_name = ?, emergency_contact_phone = ?,
                    version = ?, modified_at = ?, client_modified_at = ?, modified_by = ?
                WHERE id = ?
                """)
                .params(p.name(), p.birthDate(), p.estimatedAge(), p.sex(), p.cpf(), p.cns(), p.phone(), p.email(),
                        p.emergencyContactName(), p.emergencyContactPhone(),
                        p.version(), p.modifiedAt(), clientModifiedAt, p.modifiedBy(), p.id())
                .update();
    }

    private static Patient map(ResultSet rs, int row) throws SQLException {
        return new Patient(uuid(rs, "id"), rs.getString("name"), rs.getObject("birth_date", LocalDate.class),
                integer(rs, "estimated_age"), rs.getString("sex"), rs.getString("cpf"), rs.getString("cns"),
                rs.getString("phone"), rs.getString("email"), rs.getString("emergency_contact_name"),
                rs.getString("emergency_contact_phone"), rs.getInt("version"), time(rs, "modified_at"),
                rs.getString("modified_by"), time(rs, "created_at"), rs.getString("created_by"));
    }
}
