# Modelagem do banco

PostgreSQL 16, **um schema por serviço** (*Database per Service* lógico). Os scripts ficam em [`db/init/`](../db/init) e rodam uma única vez, na criação do volume:

| Script | Conteúdo |
|---|---|
| `01_schemas.sql` | Schemas `auth`, `clinical`, `audit` |
| `02_tables.sql` | Tabelas, restrições, índices e triggers |
| `03_seed.sql` | Profissionais, medicamentos e três atendimentos de exemplo (dados fictícios) |

Para recriar do zero (**apaga todos os dados**):

```bash
docker compose down -v && docker compose up -d
```

Convenção: tabelas e colunas em inglês, comentários em português. Valores de enumeração também em inglês (`'manchester'`, `'red'`, `'intravenous'`); a UI traduz.

---

## Diagrama

```mermaid
erDiagram
    PATIENT ||--o| MEDICAL_RECORD : "tem um"
    PATIENT ||--o{ ENCOUNTER : "é atendido em"
    ENCOUNTER ||--o{ ASSESSMENT : "registra"
    ENCOUNTER ||--o{ MEDICATION_ADMINISTRATION : "registra"
    MEDICATION ||--o{ MEDICATION_ADMINISTRATION : "é administrado em"
    ENCOUNTER |o--o| ENCOUNTER : "corrige"

    PATIENT {
        uuid id PK
        text name
        date birth_date
        smallint estimated_age
        text sex
        text cpf UK
        text cns UK
        text email
        int version
        timestamptz modified_at
    }
    MEDICAL_RECORD {
        uuid id PK
        uuid patient_id FK,UK
        text blood_type
        text_array allergies
        text_array comorbidities
        text_array continuous_medications
        int version
        timestamptz modified_at
    }
    ENCOUNTER {
        uuid id PK
        uuid patient_id FK
        text professional_id
        timestamptz started_at
        text chief_complaint
        text triage_protocol
        text triage_color
        uuid corrects_id FK
    }
    ASSESSMENT {
        uuid id PK
        uuid encounter_id FK
        timestamptz measured_at
        smallint systolic_bp
        smallint heart_rate
        smallint spo2
        smallint glasgow_total
        uuid corrects_id FK
    }
    MEDICATION_ADMINISTRATION {
        uuid id PK
        uuid encounter_id FK
        uuid medication_id FK
        numeric dose
        text dose_unit
        text route
        uuid corrects_id FK
    }
    MEDICATION {
        uuid id PK
        text name
        text presentation
        text default_route
        boolean active
    }
```

`auth.professional` e `audit.access_log` ficam fora do diagrama: não têm chave estrangeira para o schema `clinical`. Entre schemas, o profissional é referenciado pelo número de registro (`professional_id = 'CRM12345'`), sem FK, porque cada serviço é dono do seu schema.

---

## `auth`

### `auth.professional`

| Coluna | Tipo | Observação |
|---|---|---|
| `id` | uuid | PK |
| `registration` | text | Único. Login e `sub` do JWT: `CRM12345`, `COREN54321`, `RES0001` |
| `registration_type` | text | `crm`, `coren`, `rescuer`, `staff` |
| `name`, `email` | text | |
| `role` | text | `physician`, `nurse`, `rescuer`, `admin` (vai no JWT) |
| `password_hash` | text | bcrypt |
| `active` | boolean | |

---

## `clinical`

As entidades se dividem em dois grupos, conforme a decisão de que **atendimento é imutável** (Resolução CFM 1.638/2002).

### Mutáveis: podem ter conflito

`patient` e `medical_record`. Têm as colunas de sync:

| Coluna | Papel |
|---|---|
| `version` | Controlada pelo servidor, +1 a cada gravação. O client envia a `baseVersion` que conhecia; se for diferente da atual, há conflito e a Strategy decide. |
| `modified_at` | Horário da modificação no client, **corrigido** pelo desvio de relógio do lote (`hora do servidor − sentAt`). É o que o last-write-wins compara. |
| `client_modified_at` | Horário original informado pelo client (auditoria). |
| `modified_by`, `created_by`, `created_at` | Quem e quando. |
| `server_updated_at` | Última gravação no servidor, mantida por trigger. Usada pelo pull incremental (`GET /sync/pull?since=`). |

- **`patient`**: aceita vítima não identificada (`name = 'Não identificado'`, `estimated_age` no lugar de `birth_date`). `cpf` (11 dígitos) e `cns` (Cartão Nacional de Saúde, 15 dígitos) são opcionais e únicos. `email` é o destino da ficha.
- **`medical_record`**: um por pessoa (`patient_id` único), por isso `GET /prontuario/{id}` recebe o id da pessoa. Alergias, comorbidades e medicamentos de uso contínuo são `text[]`, o que permite a estratégia extra `merge-allergies` (união das listas).

### Imutáveis: só INSERT

`encounter`, `assessment` e `medication_administration`. Um erro se corrige com um **registro novo** cujo `corrects_id` aponta para o anterior; o original nunca é alterado. Têm `recorded_at` (horário no client) e `received_at` (chegada ao servidor).

- **`encounter`**: o atendimento. Triagem com `triage_protocol` (`manchester` ou `start`) e `triage_color`, validados juntos:

  | Protocolo | Cores aceitas |
  |---|---|
  | Manchester | `red`, `orange`, `yellow`, `green`, `blue` |
  | START | `red`, `yellow`, `green`, `black` |

- **`assessment`**: uma avaliação num instante, com sinais vitais (PA, FC, FR, SpO₂, temperatura, glicemia, dor) e Escala de Glasgow. Um atendimento tem várias avaliações, para mostrar a evolução. O Glasgow é gravado completo ou não é gravado, e `glasgow_total` é uma coluna calculada (3 a 15).
- **`medication_administration`**: medicamento, dose, unidade, via e horário. É o registro que evita erro de medicação na passagem para o hospital.

### Dados de apoio

- **`medication`**: inserido direto no banco (passo 9 do roteiro). Só `name` e `presentation` são obrigatórios:

  ```sql
  INSERT INTO clinical.medication (name, presentation) VALUES ('Cetoprofeno', 'Ampola 100 mg/2 mL');
  ```

  Também tem `server_updated_at` com trigger, então um `UPDATE` manual aparece no próximo pull.

### Controle do sync

| Tabela | Papel |
|---|---|
| `processed_command` | *Idempotent Receiver*: um registro por `commandId` da outbox. Reenviar um lote encontra o comando aqui e não grava de novo. |
| `sync_conflict` | Um registro por conflito resolvido: entidade, estratégia usada, resultado (`client_applied` ou `server_kept`), versões, horários e desvio de relógio. É onde a Strategy fica visível. |

---

## `audit`

### `audit.access_log`

Os campos seguem o contrato de log: `timestamp`, `service`, `source` (`server` ou `client`), `ip`, `professional_id` (nulo em requisições não autenticadas), `method`, `route`, `status`, `duration_ms`, `request_id`. A coluna `received_at` guarda quando o registro chegou ao banco, o que difere de `timestamp` nos logs enviados pelo client offline.

É **só inserção**: triggers bloqueiam `UPDATE`, `DELETE` e `TRUNCATE`, inclusive para o dono da tabela.

---

## Espelho no client (Dexie)

O client guarda no IndexedDB as mesmas entidades clínicas (E9) e a fila `outbox`, que já existe no schema do Dexie em [`apps/client/src/db/database.ts`](../apps/client/src/db/database.ts):

| Campo | Papel |
|---|---|
| `seq` | Chave auto-incremento: ordem de execução (pessoa → prontuário → atendimento) |
| `commandId` | UUID, chave de idempotência (vira `processed_command.command_id`) |
| `operation`, `entity`, `entityId`, `payload` | O comando em si |
| `baseVersion` | Versão conhecida pelo client, para detectar conflito em updates |
| `status`, `attempts`, `lastError` | Controle de reenvio |
