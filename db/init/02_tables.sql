-- Tabelas dos três schemas. Modelagem explicada em docs/modelagem-db.md.
-- Convenção: identificadores em inglês, comentários em português.

-- =====================================================================
-- auth: profissionais e credenciais (dono: serviço auth)
-- =====================================================================

CREATE TABLE auth.professional (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    registration      text        NOT NULL UNIQUE,            -- login e "sub" do JWT: CRM12345, COREN54321, RES0001
    registration_type text        NOT NULL CHECK (registration_type IN ('crm', 'coren', 'rescuer', 'staff')),
    name              text        NOT NULL,
    email             text,
    role              text        NOT NULL CHECK (role IN ('physician', 'nurse', 'rescuer', 'admin')),
    password_hash     text        NOT NULL,                   -- bcrypt
    active            boolean     NOT NULL DEFAULT true,
    created_at        timestamptz NOT NULL DEFAULT now()
);

-- =====================================================================
-- clinical: domínio clínico e controle do sync (dono: serviço clinical)
-- =====================================================================

-- Mantém server_updated_at atualizado, inclusive em UPDATEs feitos direto no banco.
-- É a coluna usada pelo pull incremental (GET /sync/pull?since=...).
CREATE FUNCTION clinical.touch_server_updated_at() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    NEW.server_updated_at := now();
    RETURN NEW;
END;
$$;

-- Medicamentos: dados de apoio, inseridos direto no banco (passo 9 do roteiro).
-- Todas as colunas além de name/presentation têm default, para o INSERT manual ser simples.
CREATE TABLE clinical.medication (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    name              text        NOT NULL,
    active_ingredient text,
    presentation      text        NOT NULL,                   -- ex.: "Ampola 1 mg/mL"
    default_route     text        CHECK (default_route IN ('intravenous', 'intramuscular', 'subcutaneous', 'oral',
                                         'sublingual', 'intraosseous', 'inhalation', 'intranasal', 'topical', 'rectal')),
    active            boolean     NOT NULL DEFAULT true,
    created_at        timestamptz NOT NULL DEFAULT now(),
    server_updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (name, presentation)
);

-- ---------------------------------------------------------------------
-- Entidades mutáveis (podem ter conflito): patient e medical_record.
-- Colunas de sync:
--   version            controlada pelo servidor, +1 a cada gravação; o client envia a baseVersion
--   modified_at        horário da modificação no client, corrigido pelo desvio de relógio do lote
--   client_modified_at horário original informado pelo client (auditoria)
--   server_updated_at  última gravação no servidor (pull incremental)
-- ---------------------------------------------------------------------

CREATE TABLE clinical.patient (
    id                      uuid        PRIMARY KEY,          -- gerado no client
    name                    text        NOT NULL,             -- vítima sem identificação: "Não identificado"
    birth_date              date,
    estimated_age           smallint    CHECK (estimated_age BETWEEN 0 AND 130),  -- quando a data é desconhecida
    sex                     text        NOT NULL DEFAULT 'unknown' CHECK (sex IN ('male', 'female', 'unknown')),
    cpf                     text        UNIQUE CHECK (cpf ~ '^[0-9]{11}$'),
    cns                     text        UNIQUE CHECK (cns ~ '^[0-9]{15}$'),       -- Cartão Nacional de Saúde
    phone                   text,
    email                   text,                             -- destino da ficha por e-mail
    emergency_contact_name  text,
    emergency_contact_phone text,

    version                 integer     NOT NULL DEFAULT 1,
    modified_at             timestamptz NOT NULL,
    client_modified_at      timestamptz,
    modified_by             text        NOT NULL,             -- professional.registration
    created_at              timestamptz NOT NULL DEFAULT now(),
    created_by              text        NOT NULL,
    server_updated_at       timestamptz NOT NULL DEFAULT now()
);

-- Um prontuário por pessoa (GET /prontuario/{id} recebe o id da pessoa).
-- Listas como text[]: permitem a estratégia extra merge-allergies (união das alergias).
CREATE TABLE clinical.medical_record (
    id                     uuid        PRIMARY KEY,           -- gerado no client
    patient_id             uuid        NOT NULL UNIQUE REFERENCES clinical.patient (id),
    blood_type             text        CHECK (blood_type IN ('A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-')),
    allergies              text[]      NOT NULL DEFAULT '{}',
    comorbidities          text[]      NOT NULL DEFAULT '{}',
    continuous_medications text[]      NOT NULL DEFAULT '{}',
    notes                  text,

    version                integer     NOT NULL DEFAULT 1,
    modified_at            timestamptz NOT NULL,
    client_modified_at     timestamptz,
    modified_by            text        NOT NULL,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text        NOT NULL,
    server_updated_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TRIGGER trg_medication_touch     BEFORE UPDATE ON clinical.medication
    FOR EACH ROW EXECUTE FUNCTION clinical.touch_server_updated_at();
CREATE TRIGGER trg_patient_touch        BEFORE UPDATE ON clinical.patient
    FOR EACH ROW EXECUTE FUNCTION clinical.touch_server_updated_at();
CREATE TRIGGER trg_medical_record_touch BEFORE UPDATE ON clinical.medical_record
    FOR EACH ROW EXECUTE FUNCTION clinical.touch_server_updated_at();

CREATE INDEX idx_medication_server_updated_at     ON clinical.medication (server_updated_at);
CREATE INDEX idx_patient_server_updated_at        ON clinical.patient (server_updated_at);
CREATE INDEX idx_medical_record_server_updated_at ON clinical.medical_record (server_updated_at);

-- ---------------------------------------------------------------------
-- Entidades imutáveis (só INSERT): encounter, assessment, medication_administration.
-- Correção = registro novo com corrects_id apontando para o anterior (Resolução CFM 1.638/2002).
--   recorded_at  horário do registro no client
--   received_at  chegada ao servidor
-- ---------------------------------------------------------------------

-- Atendimento pré-hospitalar.
CREATE TABLE clinical.encounter (
    id              uuid         PRIMARY KEY,                 -- gerado no client
    patient_id      uuid         NOT NULL REFERENCES clinical.patient (id),
    professional_id text         NOT NULL,                    -- professional.registration (outro schema: sem FK)
    started_at      timestamptz  NOT NULL,
    location        text,
    latitude        numeric(9,6) CHECK (latitude  BETWEEN -90  AND 90),
    longitude       numeric(9,6) CHECK (longitude BETWEEN -180 AND 180),
    chief_complaint text         NOT NULL,                    -- queixa principal
    triage_protocol text         NOT NULL CHECK (triage_protocol IN ('manchester', 'start')),
    triage_color    text         NOT NULL,
    destination     text,                                     -- hospital de destino
    notes           text,
    corrects_id     uuid         REFERENCES clinical.encounter (id),
    recorded_at     timestamptz  NOT NULL,
    received_at     timestamptz  NOT NULL DEFAULT now(),
    -- Manchester: vermelho, laranja, amarelo, verde, azul. START: vermelho, amarelo, verde, preto.
    CONSTRAINT encounter_triage_color_check CHECK (
        (triage_protocol = 'manchester' AND triage_color IN ('red', 'orange', 'yellow', 'green', 'blue')) OR
        (triage_protocol = 'start'      AND triage_color IN ('red', 'yellow', 'green', 'black'))
    )
);

CREATE INDEX idx_encounter_patient ON clinical.encounter (patient_id, started_at DESC);

-- Avaliação num instante: sinais vitais + Escala de Glasgow. Um atendimento tem várias.
CREATE TABLE clinical.assessment (
    id               uuid         PRIMARY KEY,                -- gerado no client
    encounter_id     uuid         NOT NULL REFERENCES clinical.encounter (id),
    professional_id  text         NOT NULL,
    measured_at      timestamptz  NOT NULL,
    systolic_bp      smallint     CHECK (systolic_bp      BETWEEN 0 AND 300),   -- mmHg
    diastolic_bp     smallint     CHECK (diastolic_bp     BETWEEN 0 AND 200),   -- mmHg
    heart_rate       smallint     CHECK (heart_rate       BETWEEN 0 AND 300),   -- bpm
    respiratory_rate smallint     CHECK (respiratory_rate BETWEEN 0 AND 80),    -- irpm
    spo2             smallint     CHECK (spo2             BETWEEN 0 AND 100),   -- %
    temperature      numeric(4,1) CHECK (temperature      BETWEEN 25 AND 45),   -- °C
    blood_glucose    smallint     CHECK (blood_glucose    BETWEEN 0 AND 1000),  -- mg/dL
    pain_score       smallint     CHECK (pain_score       BETWEEN 0 AND 10),
    glasgow_eye      smallint     CHECK (glasgow_eye      BETWEEN 1 AND 4),
    glasgow_verbal   smallint     CHECK (glasgow_verbal   BETWEEN 1 AND 5),
    glasgow_motor    smallint     CHECK (glasgow_motor    BETWEEN 1 AND 6),
    glasgow_total    smallint     GENERATED ALWAYS AS (glasgow_eye + glasgow_verbal + glasgow_motor) STORED,
    notes            text,
    corrects_id      uuid         REFERENCES clinical.assessment (id),
    recorded_at      timestamptz  NOT NULL,
    received_at      timestamptz  NOT NULL DEFAULT now(),
    -- Glasgow é registrado completo (os três componentes) ou não é registrado.
    CONSTRAINT assessment_glasgow_complete CHECK (
        num_nulls(glasgow_eye, glasgow_verbal, glasgow_motor) IN (0, 3)
    )
);

CREATE INDEX idx_assessment_encounter ON clinical.assessment (encounter_id, measured_at);

-- Medicamento administrado durante o atendimento.
CREATE TABLE clinical.medication_administration (
    id              uuid          PRIMARY KEY,                -- gerado no client
    encounter_id    uuid          NOT NULL REFERENCES clinical.encounter (id),
    medication_id   uuid          NOT NULL REFERENCES clinical.medication (id),
    professional_id text          NOT NULL,
    administered_at timestamptz   NOT NULL,
    dose            numeric(10,3) NOT NULL CHECK (dose > 0),
    dose_unit       text          NOT NULL CHECK (dose_unit IN ('mg', 'mcg', 'g', 'mL', 'IU', 'drops', 'puffs')),
    route           text          NOT NULL CHECK (route IN ('intravenous', 'intramuscular', 'subcutaneous', 'oral',
                                         'sublingual', 'intraosseous', 'inhalation', 'intranasal', 'topical', 'rectal')),
    notes           text,
    corrects_id     uuid          REFERENCES clinical.medication_administration (id),
    recorded_at     timestamptz   NOT NULL,
    received_at     timestamptz   NOT NULL DEFAULT now()
);

CREATE INDEX idx_medication_administration_encounter ON clinical.medication_administration (encounter_id, administered_at);

-- ---------------------------------------------------------------------
-- Controle do sync
-- ---------------------------------------------------------------------

-- Idempotent Receiver: cada comando da outbox é processado uma única vez.
-- Reenviar um lote encontra o command_id aqui e não grava de novo.
CREATE TABLE clinical.processed_command (
    command_id      uuid        PRIMARY KEY,
    entity          text        NOT NULL,
    entity_id       uuid        NOT NULL,
    operation       text        NOT NULL CHECK (operation IN ('create', 'update')),
    outcome         text        NOT NULL CHECK (outcome IN ('applied', 'client_applied', 'server_kept')),
    professional_id text        NOT NULL,
    processed_at    timestamptz NOT NULL DEFAULT now()
);

-- Conflitos resolvidos pela Strategy (demonstração e auditoria).
CREATE TABLE clinical.sync_conflict (
    id                  bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    command_id          uuid        NOT NULL,
    entity              text        NOT NULL CHECK (entity IN ('patient', 'medical_record')),
    entity_id           uuid        NOT NULL,
    strategy            text        NOT NULL,                 -- last-write-wins, server-wins, ...
    outcome             text        NOT NULL CHECK (outcome IN ('client_applied', 'server_kept')),
    server_version      integer     NOT NULL,
    client_base_version integer     NOT NULL,
    server_modified_at  timestamptz NOT NULL,
    client_modified_at  timestamptz NOT NULL,                 -- já corrigido pelo desvio de relógio
    clock_skew_ms       bigint,                               -- desvio aplicado (hora do servidor - sentAt do lote)
    professional_id     text        NOT NULL,
    resolved_at         timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_sync_conflict_entity ON clinical.sync_conflict (entity, entity_id);

-- =====================================================================
-- audit: log de acesso unificado (todos os serviços inserem; ninguém altera)
-- Campos = contrato de log (docs/log-contract.md).
-- =====================================================================

CREATE TABLE audit.access_log (
    id              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    "timestamp"     timestamptz NOT NULL,                     -- momento da requisição (no client, para source = 'client')
    service         text        NOT NULL,                     -- auth, clinical, document
    source          text        NOT NULL CHECK (source IN ('server', 'client')),
    ip              text,
    professional_id text,                                     -- null em requisições não autenticadas
    method          text        NOT NULL,
    route           text        NOT NULL,
    status          smallint,
    duration_ms     integer,
    request_id      text,
    received_at     timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_access_log_timestamp       ON audit.access_log ("timestamp" DESC);
CREATE INDEX idx_access_log_request_id      ON audit.access_log (request_id);
CREATE INDEX idx_access_log_professional_id ON audit.access_log (professional_id);

-- Só inserção: impede UPDATE e DELETE mesmo para o dono da tabela.
CREATE FUNCTION audit.reject_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit.access_log é só inserção (% bloqueado)', TG_OP;
END;
$$;

CREATE TRIGGER trg_access_log_append_only BEFORE UPDATE OR DELETE ON audit.access_log
    FOR EACH ROW EXECUTE FUNCTION audit.reject_change();
CREATE TRIGGER trg_access_log_no_truncate BEFORE TRUNCATE ON audit.access_log
    FOR EACH STATEMENT EXECUTE FUNCTION audit.reject_change();
