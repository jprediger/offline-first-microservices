package br.univates.medicalfield.clinical.repository;

import static br.univates.medicalfield.clinical.repository.Rows.integer;
import static br.univates.medicalfield.clinical.repository.Rows.textArray;
import static br.univates.medicalfield.clinical.repository.Rows.time;
import static br.univates.medicalfield.clinical.repository.Rows.uuid;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import br.univates.medicalfield.clinical.domain.MedicalRecord;
import br.univates.medicalfield.clinical.domain.PatientSummary;

/** clinical.medical_record, sempre lido junto com a identificação da pessoa. */
@Repository
public class MedicalRecordRepository {

    private static final String SELECT = """
            SELECT r.id, r.patient_id, r.blood_type, r.allergies, r.comorbidities, r.continuous_medications, r.notes,
                   r.version, r.modified_at, r.modified_by, r.created_at, r.created_by,
                   p.name AS patient_name, p.birth_date, p.estimated_age, p.sex
            FROM clinical.medical_record r
            JOIN clinical.patient p ON p.id = r.patient_id
            """;

    private final JdbcClient jdbc;

    public MedicalRecordRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.medical_record WHERE id = ?)").param(id)
                .query(Boolean.class).single();
    }

    public boolean existsForPatient(UUID patientId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.medical_record WHERE patient_id = ?)").param(patientId)
                .query(Boolean.class).single();
    }

    public void insert(MedicalRecord r) {
        jdbc.sql("""
                INSERT INTO clinical.medical_record
                    (id, patient_id, blood_type, allergies, comorbidities, continuous_medications, notes,
                     version, modified_at, modified_by, created_at, created_by)
                VALUES (?, ?, ?, CAST(? AS text[]), CAST(? AS text[]), CAST(? AS text[]), ?, ?, ?, ?, ?, ?)
                """)
                .params(r.id(), r.patientId(), r.bloodType(), r.allergies().toArray(String[]::new),
                        r.comorbidities().toArray(String[]::new), r.continuousMedications().toArray(String[]::new),
                        r.notes(), r.version(), r.modifiedAt(), r.modifiedBy(), r.createdAt(), r.createdBy())
                .update();
    }

    public List<MedicalRecord> findAll() {
        return jdbc.sql(SELECT + " ORDER BY p.name, r.id").query(MedicalRecordRepository::map).list();
    }

    public Optional<MedicalRecord> findByPatientId(UUID patientId) {
        return jdbc.sql(SELECT + " WHERE r.patient_id = ?").param(patientId).query(MedicalRecordRepository::map)
                .optional();
    }

    private static MedicalRecord map(ResultSet rs, int row) throws SQLException {
        UUID patientId = uuid(rs, "patient_id");
        return new MedicalRecord(uuid(rs, "id"), patientId, rs.getString("blood_type"), textArray(rs, "allergies"),
                textArray(rs, "comorbidities"), textArray(rs, "continuous_medications"), rs.getString("notes"),
                rs.getInt("version"), time(rs, "modified_at"), rs.getString("modified_by"), time(rs, "created_at"),
                rs.getString("created_by"),
                new PatientSummary(patientId, rs.getString("patient_name"), rs.getObject("birth_date", LocalDate.class),
                        integer(rs, "estimated_age"), rs.getString("sex")));
    }
}
