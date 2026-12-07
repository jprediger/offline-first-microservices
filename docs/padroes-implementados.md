# Padrões implementados

Registro vivo dos padrões de projeto **como estão no código**. É atualizado a cada entregável.

| Documento | Papel |
|---|---|
| [padroes-de-projeto.md](padroes-de-projeto.md) | O **plano**: por que cada padrão foi escolhido, esboços e riscos |
| **este arquivo** | O **estado real**: onde cada participante está, como demonstrar, o que mudou |
| [entregaveis.md](entregaveis.md) | Em qual entrega cada padrão é implementado |

## Como atualizar

Ao implementar (ou alterar) um padrão, no mesmo commit:

1. Mude o **Status** na tabela de resumo e na seção do padrão.
2. Preencha a coluna **Implementado em** dos participantes, com link para o arquivo.
3. Descreva como demonstrar o padrão rodando o sistema (rota, tela ou passo do roteiro de testes) e cite os testes automatizados.
4. Acrescente uma linha no **Histórico**, com data, entregável e o que mudou.
5. Se a implementação se afastou do plano, registre em **Desvios do plano**.

Status: `Planejado` → `Em andamento` → `Implementado`.

---

## Resumo

| # | Padrão (GoF) | Categoria | Entregável | Status | Onde |
|---|---|---|---|---|---|
| 1 | [Chain of Responsibility](#1-chain-of-responsibility) | Comportamental | E3 | Implementado | `services/*/middleware`, `clinical/filter` |
| 2 | [Decorator](#2-decorator) | Estrutural | E3 | Implementado | `clinical/audit`, `document/app/audit` |
| 3 | [Adapter](#3-adapter) | Estrutural | E6 / E7 | Implementado | `document/app/clinical_client` |
| 4 | [Observer](#4-observer) | Comportamental | E9 | Implementado | `apps/client/src/sync/connectivity.ts` |
| 5 | [Command](#5-command) | Comportamental | E9 | Implementado | `apps/client/src/sync/commands.ts`, `sync-engine.ts` |
| 6 | [Facade](#6-facade) | Estrutural | E9 | Implementado | `apps/client/src/data/clinical-facade.ts` |

Padrões de arquitetura (fora do catálogo GoF): veja [o final do documento](#padrões-de-arquitetura).

---

## 1. Chain of Responsibility

**Status:** Implementado nos três serviços · **Entregável:** E3 (elo JWT do Go antecipado no E2) · **Plano:** [padroes-de-projeto.md §4](padroes-de-projeto.md#4-chain-of-responsibility-pipeline-de-middlewares)

**Problema:** toda requisição passa por `RequestId → AccessLog → JWT → rota`, e qualquer etapa pode barrar a requisição (401).

| Papel | Previsto | Implementado em |
|---|---|---|
| Handler (Go) | `func(http.Handler) http.Handler` em `services/auth/internal/middleware/` | Cada elo recebe o próximo como parâmetro (`next http.Handler`) e devolve um `http.Handler`. A composição fica em `routes()` de [main.go](../services/auth/cmd/server/main.go): uma linha por elo (`h = middleware.AccessLog(..., h)`, `h = middleware.RequestID(h)`), e o JWT embrulha só a rota protegida em `apiRoutes()` |
| Handlers concretos (Go) | `RequestID`, `AccessLog`, `JWT` | `RequestID` em [requestid.go](../services/auth/internal/middleware/requestid.go), `AccessLog` em [accesslog.go](../services/auth/internal/middleware/accesslog.go), `RequireJWT` em [jwt.go](../services/auth/internal/middleware/jwt.go) (validação em [token.go](../services/auth/internal/token/token.go)). Destinos do log em [audit/](../services/auth/internal/audit/) |
| Handlers concretos (Java, HTTP) | `RequestIdFilter`, `AccessLogFilter`, `JwtFilter` em `clinical/filter/` | [RequestIdFilter](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/RequestIdFilter.java), [AccessLogFilter](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/AccessLogFilter.java), [JwtFilter](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/JwtFilter.java), na ordem do `@Order`; validação em [JwtValidator](../services/clinical/src/main/java/br/univates/medicalfield/clinical/security/JwtValidator.java) |
| Handlers concretos (Python) | `RequestIdMiddleware`, `AccessLogMiddleware` em `document/app/middleware/`; JWT como dependência `current_professional` | [request_id.py](../services/document/app/middleware/request_id.py), [access_log.py](../services/document/app/middleware/access_log.py) (ASGI puro), [jwt.py](../services/document/app/security/jwt.py) (`current_professional`); composição em `create_app()` de [main.py](../services/document/app/main.py) |

**Como demonstrar:** `curl http://localhost/profissional`, `/medicamento` e `/ficha/<id>/pdf` sem token → 401 `{"error": ...}` nos três serviços: o elo JWT barra e a rota não roda, mas a linha aparece em `audit.access_log` com `professional_id = null` (prova de que o AccessLog está antes do JWT). Com o token de `POST /auth/login` → a rota roda e a linha leva o registro do profissional. O mesmo JSON sai no stdout dos três (`docker compose logs -f auth clinical document`). Contrato em [log-contract.md](log-contract.md).
**Testes:** Go: [accesslog_test.go](../services/auth/internal/middleware/accesslog_test.go) (401 auditado, `request_id`, IP, panic), [jwt_test.go](../services/auth/internal/middleware/jwt_test.go) (elo externo lê o profissional gravado pelo JWT), [routes_test.go](../services/auth/cmd/server/routes_test.go), [audit_test.go](../services/auth/internal/audit/audit_test.go). Java: [FilterChainTest](../services/clinical/src/test/java/br/univates/medicalfield/clinical/filter/FilterChainTest.java) (cadeia montada como no Tomcat), [JwtValidatorTest](../services/clinical/src/test/java/br/univates/medicalfield/clinical/security/JwtValidatorTest.java) (inclui um token emitido pelo Go). Python: [test_middleware.py](../services/document/tests/test_middleware.py), [test_jwt.py](../services/document/tests/test_jwt.py) (mesmo token do Go). Integração com o banco: `postgres_integration_test.go`, `ClinicalApiIntegrationTest`, `test_postgres_integration.py`.

---

## 2. Decorator

**Status:** Implementado · **Entregável:** E3 · **Plano:** [padroes-de-projeto.md §3](padroes-de-projeto.md#3-decorator-gravação-de-log-sem-bloquear-a-requisição)

**Problema:** gravar o log de acesso no banco dentro da requisição faria a resposta esperar o INSERT. O Decorator embrulha o sink do banco com outro de mesma interface que só enfileira; uma thread repassa ao sink de dentro.

| Papel | Plano | Código |
|---|---|---|
| Componente | `AccessLogSink` / protocolo `Sink` | [AccessLogSink](../services/clinical/src/main/java/br/univates/medicalfield/clinical/audit/AccessLogSink.java); `Sink` em [sinks.py](../services/document/app/audit/sinks.py) |
| Componente concreto | sink do Postgres | [JdbcAccessLogSink](../services/clinical/src/main/java/br/univates/medicalfield/clinical/audit/JdbcAccessLogSink.java); `PostgresSink` em [sinks.py](../services/document/app/audit/sinks.py) |
| Decorator | sink assíncrono | [AsyncAccessLogSink](../services/clinical/src/main/java/br/univates/medicalfield/clinical/audit/AsyncAccessLogSink.java); `AsyncSink` em [sinks.py](../services/document/app/audit/sinks.py) (fila limitada, descarta e conta em `dropped` quando cheia, `close()` drena a fila) |
| Montagem | Composite + Decorator | [AuditConfig](../services/clinical/src/main/java/br/univates/medicalfield/clinical/audit/AuditConfig.java); `main.py` do `document`: `AsyncSink(PostgresSink(...))` |

**Como demonstrar:** `docker compose stop postgres`, fazer requisições (respondem normalmente, o stdout mostra o log), subir o banco e consultar `audit.access_log`.
**Testes:** [AccessLogSinksTest](../services/clinical/src/test/java/br/univates/medicalfield/clinical/audit/AccessLogSinksTest.java), [test_sinks.py](../services/document/tests/test_sinks.py).

## 3. Adapter

**Status:** Implementado · **Entregável:** E6 / E7 · **Plano:** [padroes-de-projeto.md §8](padroes-de-projeto.md#8-adapter-cliente-do-clinical-no-document)

**Problema:** o gerador da ficha (PDF) não deve conhecer HTTP nem o formato JSON do clinical.

| Papel | Previsto | Implementado em |
|---|---|---|
| Target | `EncounterProvider` em `app/clinical_client/port.py` | [port.py](../services/document/app/clinical_client/port.py): `EncounterProvider`, dataclasses `EncounterDetails`, `PatientInfo`, `Assessment`, `MedicationGiven`, `MedicalHistory`, e as exceções `EncounterNotFound` / `ClinicalUnavailable` |
| Adapter | `HttpClinicalAdapter` em `app/clinical_client/adapter.py` | [adapter.py](../services/document/app/clinical_client/adapter.py) (httpx, timeout de 3 s, repassa `Authorization` e `X-Request-ID`) |
| Adaptee | `GET /interno/ficha/{id}` do clinical | [EncounterReportController](../services/clinical/src/main/java/br/univates/medicalfield/clinical/controller/EncounterReportController.java) + [EncounterReportService](../services/clinical/src/main/java/br/univates/medicalfield/clinical/service/EncounterReportService.java) |
| Client | rotas da ficha | `encounter_pdf` e `encounter_email` em [main.py](../services/document/app/main.py), que só veem `app.state.encounters`; o PDF em [report/pdf.py](../services/document/app/report/pdf.py) recebe `EncounterDetails` |

**Como demonstrar:** passo 16, `GET /ficha/{id}/pdf` pelo gateway: o PDF baixa, e `SELECT service, route, request_id FROM audit.access_log ORDER BY id DESC LIMIT 2` mostra o `document` (`/ficha/{id}/pdf`) e o `clinical` (`/interno/ficha/{id}`) com o mesmo `request_id`. Com `docker compose stop clinical`, a mesma chamada responde 503 `{"error": "clinical service unavailable"}`, não 500.
**Testes:** [test_clinical_adapter.py](../services/document/tests/test_clinical_adapter.py) (`httpx.MockTransport`: headers repassados, JSON → dataclasses, 404, 5xx, rede e JSON malformado), [test_routes.py](../services/document/tests/test_routes.py) (rotas com um `EncounterProvider` falso, sem rede), [test_report.py](../services/document/tests/test_report.py); do lado do clinical, [EncounterReportTest](../services/clinical/src/test/java/br/univates/medicalfield/clinical/controller/EncounterReportTest.java) e `ClinicalApiIntegrationTest`.

---

## 4. Observer

**Status:** Implementado · **Entregável:** E9 · **Plano:** [padroes-de-projeto.md §5](padroes-de-projeto.md#5-observer-conectividade)

**Problema:** quando a conectividade muda (rede real ou a chave "Simular conectividade"), a tela atualiza o indicador e o sync começa sozinho.

| Papel | Previsto | Implementado em |
|---|---|---|
| Publisher | `ConnectivityMonitor` em `apps/client/src/sync/connectivity.ts` | [connectivity.ts](../apps/client/src/sync/connectivity.ts): `online = chave && navigator.onLine`, avisa só na mudança; a chave fica no `localStorage` |
| Subscribers | `SyncEngine`; indicador de conexão na UI | [sync-engine.ts](../apps/client/src/sync/sync-engine.ts) (`start()`: online → `requestSync()`, offline → aborta o envio em andamento); `useConnectivity` em [App.tsx](../apps/client/src/ui/App.tsx) |

**Como demonstrar:** passos 12 → 14. Desmarcar "Simular conectividade": o indicador fica vermelho e o contador de pendentes sobe a cada registro; marcar de novo: a fila zera sem clique. Desligar o Wi-Fi tem o mesmo efeito.
**Testes:** [connectivity.test.ts](../apps/client/test/connectivity.test.ts); "sincroniza sozinho na transição offline → online" em [sync-engine.test.ts](../apps/client/test/sync-engine.test.ts).

---

## 5. Command

**Status:** Implementado · **Entregável:** E9 · **Plano:** [padroes-de-projeto.md §6](padroes-de-projeto.md#6-command-fila-de-operações-offline)

**Problema:** cada operação feita offline vira um objeto guardado na fila (tabela `outbox`), executado quando a rede volta.

| Papel | Previsto | Implementado em |
|---|---|---|
| Command | `SyncCommand` em `sync/commands/sync-command.ts` | [commands.ts](../apps/client/src/sync/commands.ts) |
| Comandos concretos | `CreatePatientCommand`, `CreateMedicalRecordCommand`, `CreateEncounterCommand` | [commands.ts](../apps/client/src/sync/commands.ts) |
| Armazenamento | tabela `outbox` (`OutboxEntry`) em `db/database.ts` | [database.ts](../apps/client/src/db/database.ts) (versão 2 do schema, com as entidades e os logs locais) |
| Reconstrução | `sync/commands/registry.ts` | `commandFor(entry)` em [commands.ts](../apps/client/src/sync/commands.ts) |
| Invoker | `SyncEngine` em `sync/sync-engine.ts` | [sync-engine.ts](../apps/client/src/sync/sync-engine.ts): um ciclo por vez (também entre abas, via Web Locks), ordem de `seq`; prontuário e atendimento esperam a pessoa deles sair da fila; 2xx/409 remove, outro 4xx marca `failed` e segue, rede/5xx para e tenta de novo sozinho, 401 para e pede login |
| Receiver | API via gateway (`POST /pessoa`, `/prontuario`, `/atendimento`) | [api.ts](../packages/shared/src/api.ts) (`createPatient`, `createMedicalRecord`, `createEncounter`) |

**Como demonstrar:** passo 12: DevTools → Application → IndexedDB → `medicalfield` → `outbox` com três linhas (pessoa → prontuário → atendimento). Passo 14: aba Network com os três `POST` em ordem, depois os `GET` de apoio e o `POST /log`; a tela "Fila de sincronização" esvazia.
**Testes:** [sync-engine.test.ts](../apps/client/test/sync-engine.test.ts) (ordem, 409, 4xx, 5xx, rede, 401, um ciclo por vez, duas abas, filho esperando a pessoa, nova tentativa automática, `sending` preso).

---

## 6. Facade

**Status:** Implementado · **Entregável:** E9 · **Plano:** [padroes-de-projeto.md §7](padroes-de-projeto.md#7-facade-api-de-dados-do-client)

**Problema:** a tela chama um método só (`createEncounter`), e a fachada esconde o banco local, a fila e o sync.

| Papel | Previsto | Implementado em |
|---|---|---|
| Facade | `ClinicalFacade` em `apps/client/src/data/clinical-facade.ts` | [clinical-facade.ts](../apps/client/src/data/clinical-facade.ts): gera os UUIDs, grava local + comando numa transação do Dexie e chama `requestSync()` |
| Subsistemas | Dexie (`db/`), fila `outbox`, `SyncEngine` | [database.ts](../apps/client/src/db/database.ts), [sync-engine.ts](../apps/client/src/sync/sync-engine.ts) |
| Client | telas React em `apps/client/src/ui/` | [App.tsx](../apps/client/src/ui/App.tsx), [screens.tsx](../apps/client/src/ui/screens.tsx): só conhecem a fachada (e o monitor/engine para o indicador e a fila) |

**Como demonstrar:** passo 7 (online, o atendimento sai na hora) e passo 12 (offline, confirmação instantânea e o item na fila), pelo mesmo método `createEncounter`.
**Testes:** [clinical-facade.test.ts](../apps/client/test/clinical-facade.test.ts) (UUIDs, transação atômica, payload do POST sem os campos de exibição).

---

## Padrões de arquitetura

Não entram na contagem dos padrões GoF, mas são decisões do projeto e ficam registrados aqui.

| Padrão | Entregável | Status | Onde |
|---|---|---|---|
| API Gateway | E0 | Implementado | [gateway/nginx.conf](../gateway/nginx.conf): ponto de entrada único na porta 80, roteamento por caminho, propagação do `X-Request-ID` |
| Database per Service (lógico) | E0 | Implementado | [db/init/01_schemas.sql](../db/init/01_schemas.sql): um schema por serviço (`auth`, `clinical`, `audit`) |
| Idempotent Receiver | E4 / E7 | Implementado | `POST /pessoa`, `/prontuario` e `/atendimento` recebem o UUID do client; o reenvio devolve `409`, tratado pelo client como concluído. `POST /log`: um registro `client` com o mesmo `request_id` não é gravado de novo ([store.py](../services/document/app/logs/store.py)) |

---

## Desvios do plano

- **E6, gRPC descartado:** a chamada document → clinical virou REST (`GET /interno/ficha/{id}`, fora do gateway), em vez de um servidor gRPC com `proto/clinical.proto` e interceptors. Era uma chamada só; REST reaproveita o `JwtFilter`, o `AccessLogFilter`, o OpenAPI e os testes do clinical. O Adapter continua, com outro Adaptee. Decisão 6 do README.
- **E5, sync removido:** o push/pull e o Strategy de conflitos foram implementados e depois retirados; a sincronização ficou no client (E9) sobre as rotas REST. O Decorator (log assíncrono) ocupa a vaga do Strategy.
- **E5, status do push em minúsculas** (`applied`, `duplicate`, `conflict_resolved`, `missing_dependency`, `rejected`), como os outros valores do JSON, em vez das maiúsculas do esboço.
- **E7, sem `ReportService`:** as rotas chamam o `EncounterProvider` e o `render_encounter` direto; uma classe a mais não teria regra nenhuma.
- **E9, Command em um arquivo só:** `SyncCommand`, os três comandos e a reconstrução (`commandFor`) ficam em `sync/commands.ts`, em vez da pasta `sync/commands/` com `registry.ts`. Sem `Update*Command` (a API só cria) nem `SendLogsCommand`: os logs locais ficam na tabela `logs` e o `SyncEngine` envia em `POST /log` no fim de cada ciclo, sem passar pela `outbox`.
- **E9, logs do client:** o client guarda **toda** requisição que faz à API (menos o próprio `POST /log`), com `status` e `duration_ms` nulos quando não houve resposta, e envia no sync. Os ids vêm do `X-Request-ID` da requisição.
- **E8, auditoria por `GET /log`:** a tela de auditoria do portal lê `audit.access_log` por uma rota nova do document (`GET /log`, protegida, filtros `service`, `source`, `professional_id`, paginação `limit`/`offset`), no mesmo caminho do `POST /log`.

- **E3, auth (Go), montagem da cadeia simplificada:** o esboço usava fábricas `func(...) func(http.Handler) http.Handler` e um helper `Chain`. O código final tira essa camada: cada elo recebe a configuração e o próximo de uma vez (`AccessLog(service, sink, next)`, `RequireJWT(tokens, next)`), e o `routes()` monta a cadeia em linhas que embrulham a anterior. O padrão e a ordem são os mesmos; a leitura ficou mais direta.
- **E3, clinical:** o `JwtFilter` é um filtro do Servlet e roda antes do roteamento do Spring MVC. Por isso uma rota inexistente chamada sem token responde 401, e não 404 como no `auth` e no `document` (onde o JWT é por rota). Aceito: o gateway só encaminha os prefixos conhecidos, e a cadeia e a auditoria continuam iguais.

---

## Histórico

| Data | Entregável | Mudança |
|---|---|---|
| 2026-12-07 | E0 | Registro criado. API Gateway e Database per Service implementados no scaffolding; padrões GoF planejados. |
| 2026-12-07 | E2 | Chain of Responsibility em andamento: elo JWT do Go (`RequireJWT`) e `Chain` no `auth`. `RequestID` e `AccessLog` ficam para o E3. |
| 2026-12-07 | E3 | Chain of Responsibility implementado (HTTP) nos três serviços: `RequestID → AccessLog → JWT → rota`, com gravação em `audit.access_log` (fila assíncrona, best-effort) e no stdout. Interceptors gRPC ficam para o E6. |
| 2026-12-07 | E5 | Strategy implementado (`last-write-wins` e `server-wins`, por `SYNC_STRATEGY`) e Idempotent Receiver no `POST /sync/push`. |
| 2026-12-07 | E5 | Sync do backend e Strategy removidos; Decorator (`AsyncAccessLogSink`, `AsyncSink`) registrado como padrão. |
| 2026-12-07 | E6 | gRPC descartado: a chamada document → clinical virou REST (`GET /interno/ficha/{id}`). Sem interceptors gRPC; a Chain of Responsibility do clinical cobre a rota interna. |
| 2026-12-07 | E7 | Adapter implementado (`HttpClinicalAdapter`). `POST /log` idempotente pelo `request_id`. |
| 2026-12-07 | E8 / E9 | Observer (`ConnectivityMonitor`), Command (`SyncCommand`, `SyncEngine`) e Facade (`ClinicalFacade`) implementados no client. Portal com as listagens, a ficha (PDF e e-mail) e a auditoria (`GET /log` no document). |
| 2026-12-07 | E3 | Chain of Responsibility no auth: saem o tipo `Middleware` e o helper `Chain`; os elos recebem `next` como parâmetro e a cadeia é montada linha a linha em `routes()`. |
