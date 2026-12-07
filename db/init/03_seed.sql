-- Dados iniciais de DESENVOLVIMENTO. Pessoas e profissionais são fictícios.
--
-- Todos os profissionais usam a senha de desenvolvimento 'medicalfield-dev'.
-- O hash bcrypt é gerado pelo próprio PostgreSQL (pgcrypto, prefixo $2a$, compatível com o bcrypt do Go).
-- Troque as senhas antes de expor a VM.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- =====================================================================
-- auth
-- =====================================================================

INSERT INTO auth.professional (registration, registration_type, name, email, role, password_hash) VALUES
    ('CRM12345',   'crm',     'Dra. Helena Martins',  'helena.martins@medicalfield.local',  'physician', crypt('medicalfield-dev', gen_salt('bf', 10))),
    ('COREN54321', 'coren',   'Enf. Rafael Costa',    'rafael.costa@medicalfield.local',    'nurse',     crypt('medicalfield-dev', gen_salt('bf', 10))),
    ('RES0001',    'rescuer', 'Socorrista Bruno Lima','bruno.lima@medicalfield.local',      'rescuer',   crypt('medicalfield-dev', gen_salt('bf', 10))),
    ('ADM0001',    'staff',   'Central de Regulação', 'central@medicalfield.local',         'admin',     crypt('medicalfield-dev', gen_salt('bf', 10)));

-- =====================================================================
-- clinical: medicamentos (dados de apoio)
-- =====================================================================

INSERT INTO clinical.medication (name, active_ingredient, presentation, default_route) VALUES
    ('Adrenalina',             'epinefrina',            'Ampola 1 mg/mL',          'intravenous'),
    ('Amiodarona',             'cloridrato de amiodarona', 'Ampola 150 mg/3 mL',   'intravenous'),
    ('Atropina',               'sulfato de atropina',   'Ampola 0,25 mg/mL',       'intravenous'),
    ('Diazepam',               'diazepam',              'Ampola 10 mg/2 mL',       'intravenous'),
    ('Midazolam',              'midazolam',             'Ampola 15 mg/3 mL',       'intravenous'),
    ('Dipirona',               'dipirona sódica',       'Ampola 500 mg/mL',        'intravenous'),
    ('Morfina',                'sulfato de morfina',    'Ampola 10 mg/mL',         'intravenous'),
    ('Naloxona',               'cloridrato de naloxona','Ampola 0,4 mg/mL',        'intravenous'),
    ('Ondansetrona',           'ondansetrona',          'Ampola 4 mg/2 mL',        'intravenous'),
    ('Glicose 50%',            'glicose',               'Ampola 10 mL',            'intravenous'),
    ('Soro fisiológico 0,9%',  'cloreto de sódio',      'Frasco 500 mL',           'intravenous'),
    ('AAS',                    'ácido acetilsalicílico','Comprimido 100 mg',       'oral'),
    ('Salbutamol',             'sulfato de salbutamol', 'Aerossol 100 mcg/dose',   'inhalation');

-- =====================================================================
-- clinical: pessoas, prontuários e atendimentos de exemplo
-- (para as listagens do portal já terem dados nos passos 3 e 4 do roteiro)
-- =====================================================================

INSERT INTO clinical.patient (id, name, birth_date, estimated_age, sex, cpf, phone, email,
                              emergency_contact_name, emergency_contact_phone,
                              modified_at, client_modified_at, modified_by, created_by) VALUES
    ('0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001', 'Marcos Pereira', '1971-03-14', NULL, 'male', '52998224725',
     '51999990001', 'marcos.pereira@example.com', 'Lúcia Pereira', '51999990002',
     '2026-12-01 14:05-03', '2026-12-01 14:05-03', 'RES0001', 'RES0001'),
    ('0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1002', 'Juliana Alves', '1994-08-22', NULL, 'female', NULL,
     '51999990003', 'juliana.alves@example.com', 'Carlos Alves', '51999990004',
     '2026-12-03 08:40-03', '2026-12-03 08:40-03', 'COREN54321', 'COREN54321'),
    ('0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1003', 'Não identificado', NULL, 30, 'male', NULL,
     NULL, NULL, NULL, NULL,
     '2026-12-05 22:15-03', '2026-12-05 22:15-03', 'CRM12345', 'CRM12345');

INSERT INTO clinical.medical_record (id, patient_id, blood_type, allergies, comorbidities, continuous_medications, notes,
                                     modified_at, client_modified_at, modified_by, created_by) VALUES
    ('7d3e2a10-1c4b-4f6e-8b2a-6a1d0c9b2001', '0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001', 'O+',
     '{"dipirona"}', '{"hipertensão arterial","diabetes tipo 2"}', '{"losartana 50 mg","metformina 850 mg"}', NULL,
     '2026-12-01 14:06-03', '2026-12-01 14:06-03', 'RES0001', 'RES0001'),
    ('7d3e2a10-1c4b-4f6e-8b2a-6a1d0c9b2002', '0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1002', 'A-',
     '{}', '{"asma"}', '{"budesonida + formoterol"}', NULL,
     '2026-12-03 08:41-03', '2026-12-03 08:41-03', 'COREN54321', 'COREN54321'),
    ('7d3e2a10-1c4b-4f6e-8b2a-6a1d0c9b2003', '0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1003', NULL,
     '{}', '{}', '{}', 'Vítima sem documentos, encontrada inconsciente.',
     '2026-12-05 22:16-03', '2026-12-05 22:16-03', 'CRM12345', 'CRM12345');

INSERT INTO clinical.encounter (id, patient_id, professional_id, started_at, location, latitude, longitude,
                                chief_complaint, triage_protocol, triage_color, destination, notes, recorded_at) VALUES
    ('c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3001', '0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1001', 'RES0001',
     '2026-12-01 14:02-03', 'BR-386, km 350, Lajeado/RS', -29.467100, -51.961300,
     'Dor torácica em aperto há 40 minutos', 'manchester', 'orange', 'Hospital Bruno Born', NULL,
     '2026-12-01 14:07-03'),
    ('c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3002', '0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1002', 'COREN54321',
     '2026-12-03 08:35-03', 'Rua Júlio de Castilhos, 1200, Lajeado/RS', NULL, NULL,
     'Crise asmática com dispneia', 'manchester', 'yellow', 'UPA Lajeado', NULL,
     '2026-12-03 08:42-03'),
    ('c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3003', '0b9c6f0e-5a7d-4d0b-9a51-2f6c1e3a1003', 'CRM12345',
     '2026-12-05 22:10-03', 'Enchente, bairro Conservas, Lajeado/RS', -29.452000, -51.958000,
     'Rebaixamento do nível de consciência após afogamento', 'start', 'red', 'Hospital Bruno Born',
     'Atendimento em cenário de múltiplas vítimas.', '2026-12-05 22:18-03');

INSERT INTO clinical.assessment (id, encounter_id, professional_id, measured_at, systolic_bp, diastolic_bp, heart_rate,
                                 respiratory_rate, spo2, temperature, blood_glucose, pain_score,
                                 glasgow_eye, glasgow_verbal, glasgow_motor, recorded_at) VALUES
    ('e5b2a3c4-0d9e-4f8b-b7a6-4e3d2c1b4001', 'c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3001', 'RES0001',
     '2026-12-01 14:04-03', 160, 95, 104, 22, 94, 36.7, 182, 8, 4, 5, 6, '2026-12-01 14:07-03'),
    ('e5b2a3c4-0d9e-4f8b-b7a6-4e3d2c1b4002', 'c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3002', 'COREN54321',
     '2026-12-03 08:37-03', 130, 85, 118, 30, 89, 36.9, NULL, 3, 4, 5, 6, '2026-12-03 08:42-03'),
    ('e5b2a3c4-0d9e-4f8b-b7a6-4e3d2c1b4003', 'c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3003', 'CRM12345',
     '2026-12-05 22:12-03', 90, 60, 48, 8, 82, 34.8, 95, NULL, 1, 2, 4, '2026-12-05 22:18-03');

INSERT INTO clinical.medication_administration (id, encounter_id, medication_id, professional_id, administered_at,
                                                dose, dose_unit, route, notes, recorded_at)
SELECT v.id::uuid, v.encounter_id::uuid, m.id, v.professional_id, v.administered_at::timestamptz,
       v.dose, v.dose_unit, v.route, v.notes, v.recorded_at::timestamptz
FROM (VALUES
    ('f6c3b4d5-1e0f-4a9c-c8b7-5f4e3d2c5001', 'c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3001', 'AAS', 'Comprimido 100 mg',
     'RES0001', '2026-12-01 14:05-03', 300, 'mg', 'oral', 'Mastigado.', '2026-12-01 14:07-03'),
    ('f6c3b4d5-1e0f-4a9c-c8b7-5f4e3d2c5002', 'c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3002', 'Salbutamol', 'Aerossol 100 mcg/dose',
     'COREN54321', '2026-12-03 08:38-03', 4, 'puffs', 'inhalation', NULL, '2026-12-03 08:42-03'),
    ('f6c3b4d5-1e0f-4a9c-c8b7-5f4e3d2c5003', 'c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3003', 'Soro fisiológico 0,9%', 'Frasco 500 mL',
     'CRM12345', '2026-12-05 22:14-03', 500, 'mL', 'intravenous', 'Aquecido.', '2026-12-05 22:18-03')
) AS v (id, encounter_id, medication_name, presentation, professional_id, administered_at,
        dose, dose_unit, route, notes, recorded_at)
JOIN clinical.medication m ON m.name = v.medication_name AND m.presentation = v.presentation;
