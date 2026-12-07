package br.univates.medicalfield.clinical.repository;

import static br.univates.medicalfield.clinical.repository.Rows.integer;
import static br.univates.medicalfield.clinical.repository.Rows.time;
import static br.univates.medicalfield.clinical.repository.Rows.uuid;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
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

    public boolean existsByCpf(String cpf) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.patient WHERE cpf = ?)").param(cpf)
                .query(Boolean.class).single();
    }

    public boolean existsByCns(String cns) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.patient WHERE cns = ?)").param(cns)
                .query(Boolean.class).single();
    }

    public Optional<Patient> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(PatientRepository::map).optional();
    }

    public void insert(Patient p) {
        jdbc.sql("""
                INSERT INTO clinical.patient
                    (id, name, birth_date, estimated_age, sex, cpf, cns, phone, email,
                     emergency_contact_name, emergency_contact_phone,
                     version, modified_at, modified_by, created_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(p.id(), p.name(), p.birthDate(), p.estimatedAge(), p.sex(), p.cpf(), p.cns(), p.phone(),
                        p.email(), p.emergencyContactName(), p.emergencyContactPhone(),
                        p.version(), p.modifiedAt(), p.modifiedBy(), p.createdAt(), p.createdBy())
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
