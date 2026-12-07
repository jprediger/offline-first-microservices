package br.univates.medicalfield.clinical.repository;

import static br.univates.medicalfield.clinical.repository.Rows.integer;
import static br.univates.medicalfield.clinical.repository.Rows.time;
import static br.univates.medicalfield.clinical.repository.Rows.uuid;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import br.univates.medicalfield.clinical.domain.Assessment;
import br.univates.medicalfield.clinical.domain.Encounter;
import br.univates.medicalfield.clinical.domain.MedicationAdministration;

/**
 * clinical.encounter, assessment e medication_administration. Só INSERT: são
 * registros imutáveis. As leituras fazem três consultas com o mesmo filtro
 * (atendimentos, avaliações e medicações), sem N+1.
 */
@Repository
public class EncounterRepository {

    /** Filtros das leituras. Usam o alias "e" (clinical.encounter) e o parâmetro :id. */
    private enum Filter {
        ALL("TRUE"),
        BY_PATIENT("e.patient_id = :id"),
        BY_ID("e.id = :id");

        final String where;

        Filter(String where) {
            this.where = where;
        }
    }

    private final JdbcClient jdbc;

    public EncounterRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical.encounter WHERE id = ?)").param(id)
                .query(Boolean.class).single();
    }

    /** A pessoa de um atendimento, para conferir o corrects_id. */
    public Optional<UUID> findPatientId(UUID encounterId) {
        return jdbc.sql("SELECT patient_id FROM clinical.encounter WHERE id = ?").param(encounterId)
                .query(UUID.class).optional();
    }

    /** Grava o atendimento e os filhos. Chamar dentro de uma transação. */
    public void insert(Encounter e) {
        jdbc.sql("""
                INSERT INTO clinical.encounter
                    (id, patient_id, professional_id, started_at, location, latitude, longitude, chief_complaint,
                     triage_protocol, triage_color, destination, notes, corrects_id, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(e.id(), e.patientId(), e.professionalId(), e.startedAt(), e.location(), e.latitude(),
                        e.longitude(), e.chiefComplaint(), e.triageProtocol(), e.triageColor(), e.destination(),
                        e.notes(), e.correctsId(), e.recordedAt())
                .update();
        for (Assessment a : e.assessments()) {
            jdbc.sql("""
                    INSERT INTO clinical.assessment
                        (id, encounter_id, professional_id, measured_at, systolic_bp, diastolic_bp, heart_rate,
                         respiratory_rate, spo2, temperature, blood_glucose, pain_score,
                         glasgow_eye, glasgow_verbal, glasgow_motor, notes, recorded_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(a.id(), a.encounterId(), a.professionalId(), a.measuredAt(), a.systolicBp(),
                            a.diastolicBp(), a.heartRate(), a.respiratoryRate(), a.spo2(), a.temperature(),
                            a.bloodGlucose(), a.painScore(), a.glasgowEye(), a.glasgowVerbal(), a.glasgowMotor(),
                            a.notes(), a.recordedAt())
                    .update();
        }
        for (MedicationAdministration m : e.medicationAdministrations()) {
            jdbc.sql("""
                    INSERT INTO clinical.medication_administration
                        (id, encounter_id, medication_id, professional_id, administered_at, dose, dose_unit, route,
                         notes, recorded_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(m.id(), m.encounterId(), m.medicationId(), m.professionalId(), m.administeredAt(),
                            m.dose(), m.doseUnit(), m.route(), m.notes(), m.recordedAt())
                    .update();
        }
    }

    public List<Encounter> findAll() {
        return load(Filter.ALL, null);
    }

    public List<Encounter> findByPatientId(UUID patientId) {
        return load(Filter.BY_PATIENT, patientId);
    }

    public Optional<Encounter> findById(UUID id) {
        return load(Filter.BY_ID, id).stream().findFirst();
    }

    private List<Encounter> load(Filter filter, UUID id) {
        Map<UUID, List<Assessment>> assessments = new HashMap<>();
        statement("""
                SELECT a.* FROM clinical.assessment a
                JOIN clinical.encounter e ON e.id = a.encounter_id
                WHERE %s ORDER BY a.measured_at, a.id
                """, filter, id)
                .query(EncounterRepository::mapAssessment).list()
                .forEach(a -> assessments.computeIfAbsent(a.encounterId(), k -> new ArrayList<>()).add(a));

        Map<UUID, List<MedicationAdministration>> medications = new HashMap<>();
        statement("""
                SELECT m.*, md.name AS medication_name FROM clinical.medication_administration m
                JOIN clinical.encounter e ON e.id = m.encounter_id
                JOIN clinical.medication md ON md.id = m.medication_id
                WHERE %s ORDER BY m.administered_at, m.id
                """, filter, id)
                .query(EncounterRepository::mapAdministration).list()
                .forEach(m -> medications.computeIfAbsent(m.encounterId(), k -> new ArrayList<>()).add(m));

        return statement("""
                SELECT e.*, p.name AS patient_name FROM clinical.encounter e
                JOIN clinical.patient p ON p.id = e.patient_id
                WHERE %s ORDER BY e.started_at DESC, e.id
                """, filter, id)
                .query((rs, row) -> {
                    UUID encounterId = uuid(rs, "id");
                    return mapEncounter(rs, assessments.getOrDefault(encounterId, List.of()),
                            medications.getOrDefault(encounterId, List.of()));
                })
                .list();
    }

    /** O filtro vem do enum (nunca de entrada externa); o valor vai como parâmetro. */
    private JdbcClient.StatementSpec statement(String template, Filter filter, UUID id) {
        JdbcClient.StatementSpec spec = jdbc.sql(template.formatted(filter.where));
        return filter == Filter.ALL ? spec : spec.param("id", id);
    }

    private static Encounter mapEncounter(ResultSet rs, List<Assessment> assessments,
            List<MedicationAdministration> medications) throws SQLException {
        return new Encounter(uuid(rs, "id"), uuid(rs, "patient_id"), rs.getString("patient_name"),
                rs.getString("professional_id"), time(rs, "started_at"), rs.getString("location"),
                rs.getBigDecimal("latitude"), rs.getBigDecimal("longitude"), rs.getString("chief_complaint"),
                rs.getString("triage_protocol"), rs.getString("triage_color"), rs.getString("destination"),
                rs.getString("notes"), uuid(rs, "corrects_id"), time(rs, "recorded_at"), time(rs, "received_at"),
                List.copyOf(assessments), List.copyOf(medications));
    }

    private static Assessment mapAssessment(ResultSet rs, int row) throws SQLException {
        return new Assessment(uuid(rs, "id"), uuid(rs, "encounter_id"), rs.getString("professional_id"),
                time(rs, "measured_at"), integer(rs, "systolic_bp"), integer(rs, "diastolic_bp"),
                integer(rs, "heart_rate"), integer(rs, "respiratory_rate"), integer(rs, "spo2"),
                rs.getBigDecimal("temperature"), integer(rs, "blood_glucose"), integer(rs, "pain_score"),
                integer(rs, "glasgow_eye"), integer(rs, "glasgow_verbal"), integer(rs, "glasgow_motor"),
                integer(rs, "glasgow_total"), rs.getString("notes"), time(rs, "recorded_at"));
    }

    private static MedicationAdministration mapAdministration(ResultSet rs, int row) throws SQLException {
        return new MedicationAdministration(uuid(rs, "id"), uuid(rs, "encounter_id"), uuid(rs, "medication_id"),
                rs.getString("medication_name"), rs.getString("professional_id"), time(rs, "administered_at"),
                rs.getBigDecimal("dose"), rs.getString("dose_unit"), rs.getString("route"), rs.getString("notes"),
                time(rs, "recorded_at"));
    }
}
