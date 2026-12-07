-- Executado uma única vez, na criação do volume do PostgreSQL.
-- Um schema por serviço: cada serviço é dono dos seus dados.

CREATE SCHEMA IF NOT EXISTS auth;      -- dono: auth (Go)
CREATE SCHEMA IF NOT EXISTS clinical;  -- dono: clinical (Java)
CREATE SCHEMA IF NOT EXISTS audit;     -- compartilhado, só inserção (access_log)

-- Tabelas: 02_tables.sql (E1). Seed: 03_seed.sql (E1).
