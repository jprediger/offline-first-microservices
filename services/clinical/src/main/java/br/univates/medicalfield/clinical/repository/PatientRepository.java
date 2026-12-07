package br.univates.medicalfield.clinical.repository;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import br.univates.medicalfield.clinical.domain.Patient;

/** clinical.patient. */
@Repository
public class PatientRepository {

    private final JdbcClient jdbc;

    public PatientRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.patient WHERE id = ?)").param(id)
                .query(Boolean.class).single();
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
}
