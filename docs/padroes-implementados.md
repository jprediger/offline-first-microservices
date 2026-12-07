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
| 1 | [Chain of Responsibility](#1-chain-of-responsibility) | Comportamental | E3 | Implementado (HTTP; gRPC no E6) | `services/*/middleware`, `clinical/filter` |
| 2 | [Strategy](#2-strategy) | Comportamental | E5 | Planejado | `clinical/sync/strategy` |
| 3 | [Adapter](#3-adapter) | Estrutural | E6 / E7 | Planejado | `document/app/grpc_client` |
| 4 | [Observer](#4-observer) | Comportamental | E9 | Planejado | `apps/client/src/sync` |
| 5 | [Command](#5-command) | Comportamental | E9 | Planejado | `apps/client/src/sync/commands` |
| 6 | [Facade](#6-facade) | Estrutural | E9 | Planejado | `apps/client/src/data` |

Padrões de arquitetura (fora do catálogo GoF): veja [o final do documento](#padrões-de-arquitetura).

---

## 1. Chain of Responsibility

**Status:** Implementado nos três serviços (HTTP); os interceptors gRPC entram no E6 · **Entregável:** E3 (elo JWT do Go antecipado no E2) · **Plano:** [padroes-de-projeto.md §4](padroes-de-projeto.md#4-chain-of-responsibility-pipeline-de-middlewares)

**Problema:** toda requisição passa por `RequestId → AccessLog → JWT → rota`, e qualquer etapa pode barrar a requisição (401).

| Papel | Previsto | Implementado em |
|---|---|---|
| Handler (Go) | `func(http.Handler) http.Handler` em `services/auth/internal/middleware/` | Tipo `Middleware` e `Chain` em [chain.go](../services/auth/internal/middleware/chain.go); composição em `routes()` de [main.go](../services/auth/cmd/server/main.go) |
| Handlers concretos (Go) | `RequestID`, `AccessLog`, `JWT` | `RequestID` em [requestid.go](../services/auth/internal/middleware/requestid.go), `AccessLog` em [accesslog.go](../services/auth/internal/middleware/accesslog.go), `RequireJWT` em [jwt.go](../services/auth/internal/middleware/jwt.go) (validação em [token.go](../services/auth/internal/token/token.go)). Destinos do log em [audit/](../services/auth/internal/audit/) |
| Handlers concretos (Java, HTTP) | `RequestIdFilter`, `AccessLogFilter`, `JwtFilter` em `clinical/filter/` | [RequestIdFilter](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/RequestIdFilter.java), [AccessLogFilter](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/AccessLogFilter.java), [JwtFilter](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/JwtFilter.java), na ordem do `@Order`; validação em [JwtValidator](../services/clinical/src/main/java/br/univates/medicalfield/clinical/security/JwtValidator.java) |
| Handlers concretos (Java, gRPC) | `ServerInterceptor`s em `clinical/grpc/` | E6 |
| Handlers concretos (Python) | `RequestIdMiddleware`, `AccessLogMiddleware` em `document/app/middleware/`; JWT como dependência `current_professional` | [request_id.py](../services/document/app/middleware/request_id.py), [access_log.py](../services/document/app/middleware/access_log.py) (ASGI puro), [jwt.py](../services/document/app/security/jwt.py) (`current_professional`); composição em `create_app()` de [main.py](../services/document/app/main.py) |

**Como demonstrar:** `curl http://localhost/profissional`, `/medicamento` e `/ficha/<id>/pdf` sem token → 401 `{"error": ...}` nos três serviços: o elo JWT barra e a rota não roda, mas a linha aparece em `audit.access_log` com `professional_id = null` (prova de que o AccessLog está antes do JWT). Com o token de `POST /auth/login` → a rota roda e a linha leva o registro do profissional. O mesmo JSON sai no stdout dos três (`docker compose logs -f auth clinical document`). Contrato em [log-contract.md](log-contract.md).
**Testes:** Go: [accesslog_test.go](../services/auth/internal/middleware/accesslog_test.go) (401 auditado, `request_id`, IP, panic), [jwt_test.go](../services/auth/internal/middleware/jwt_test.go) (`TestChainOrder`), [routes_test.go](../services/auth/cmd/server/routes_test.go), [audit_test.go](../services/auth/internal/audit/audit_test.go). Java: [FilterChainTest](../services/clinical/src/test/java/br/univates/medicalfield/clinical/filter/FilterChainTest.java) (cadeia montada como no Tomcat), [JwtValidatorTest](../services/clinical/src/test/java/br/univates/medicalfield/clinical/security/JwtValidatorTest.java) (inclui um token emitido pelo Go). Python: [test_middleware.py](../services/document/tests/test_middleware.py), [test_jwt.py](../services/document/tests/test_jwt.py) (mesmo token do Go). Integração com o banco: `postgres_integration_test.go`, `ClinicalApiIntegrationTest`, `test_postgres_integration.py`.

---

## 2. Strategy

**Status:** Planejado · **Entregável:** E5 · **Plano:** [padroes-de-projeto.md §3](padroes-de-projeto.md#3-strategy-resolução-de-conflitos)

**Problema:** quando o mesmo registro muda no servidor e no client, a regra que decide quem vence é trocável por configuração.

| Papel | Previsto | Implementado em |
|---|---|---|
| Strategy | `ConflictResolutionStrategy` | — |
| Estratégias concretas | `LastWriteWinsStrategy`, `ServerWinsStrategy` | — |
| Context | `SyncService` | — |
| Seleção | propriedade de configuração do `clinical` | — |

**Como demonstrar:** —
**Testes:** —

---

## 3. Adapter

**Status:** Planejado · **Entregável:** E6 / E7 · **Plano:** [padroes-de-projeto.md §8](padroes-de-projeto.md#8-adapter-cliente-grpc-do-document)

**Problema:** o gerador da ficha (PDF) não deve conhecer gRPC nem tipos protobuf.

| Papel | Previsto | Implementado em |
|---|---|---|
| Target | `EncounterProvider` em `app/grpc_client/port.py` | — |
| Adapter | `GrpcClinicalAdapter` em `app/grpc_client/adapter.py` | — |
| Adaptee | `ClinicalServiceStub`, gerado de `proto/clinical.proto` | — |
| Client | `ReportService` em `app/report/service.py` | — |

**Como demonstrar:** —
**Testes:** —

---

## 4. Observer

**Status:** Planejado · **Entregável:** E9 · **Plano:** [padroes-de-projeto.md §5](padroes-de-projeto.md#5-observer-conectividade)

**Problema:** quando a conectividade muda (rede real ou a chave "Simular conectividade"), a tela atualiza o indicador e o sync começa sozinho.

| Papel | Previsto | Implementado em |
|---|---|---|
| Publisher | `ConnectivityMonitor` em `apps/client/src/sync/connectivity.ts` | — |
| Subscribers | `SyncEngine`; indicador de conexão na UI | — |

**Como demonstrar:** —
**Testes:** —

---

## 5. Command

**Status:** Planejado · **Entregável:** E9 · **Plano:** [padroes-de-projeto.md §6](padroes-de-projeto.md#6-command-fila-de-operações-offline)

**Problema:** cada operação feita offline vira um objeto guardado na fila (tabela `outbox`), executado quando a rede volta.

| Papel | Previsto | Implementado em |
|---|---|---|
| Command | `SyncCommand` em `sync/commands/sync-command.ts` | — |
| Comandos concretos | `CreatePatientCommand`, `CreateMedicalRecordCommand`, `CreateEncounterCommand` | — |
| Armazenamento | tabela `outbox` (`OutboxEntry`) em `db/database.ts` | [database.ts](../apps/client/src/db/database.ts) (só o schema, E0) |
| Reconstrução | `sync/commands/registry.ts` | — |
| Invoker | `SyncEngine` em `sync/sync-engine.ts` | — |
| Receiver | API via gateway (`POST /sync/push`) | — |

**Como demonstrar:** —
**Testes:** —

---

## 6. Facade

**Status:** Planejado · **Entregável:** E9 · **Plano:** [padroes-de-projeto.md §7](padroes-de-projeto.md#7-facade-api-de-dados-do-client)

**Problema:** a tela chama um método só (`createEncounter`), e a fachada esconde o banco local, a fila e o sync.

| Papel | Previsto | Implementado em |
|---|---|---|
| Facade | `ClinicalFacade` em `apps/client/src/data/clinical-facade.ts` | — |
| Subsistemas | Dexie (`db/`), fila `outbox`, `SyncEngine` | — |
| Client | telas React em `apps/client/src/ui/` | — |

**Como demonstrar:** —
**Testes:** —

---

## Padrões de arquitetura

Não entram na contagem dos padrões GoF, mas são decisões do projeto e ficam registrados aqui.

| Padrão | Entregável | Status | Onde |
|---|---|---|---|
| API Gateway | E0 | Implementado | [gateway/nginx.conf](../gateway/nginx.conf): ponto de entrada único na porta 80, roteamento por caminho, propagação do `X-Request-ID` |
| Database per Service (lógico) | E0 | Implementado | [db/init/01_schemas.sql](../db/init/01_schemas.sql): um schema por serviço (`auth`, `clinical`, `audit`) |
| Idempotent Receiver | E5 | Planejado | `POST /sync/push` com upsert por UUID gerado no client |

---

## Desvios do plano

- **E3, clinical:** o `JwtFilter` é um filtro do Servlet e roda antes do roteamento do Spring MVC. Por isso uma rota inexistente chamada sem token responde 401, e não 404 como no `auth` e no `document` (onde o JWT é por rota). Aceito: o gateway só encaminha os prefixos conhecidos, e a cadeia e a auditoria continuam iguais.

---

## Histórico

| Data | Entregável | Mudança |
|---|---|---|
| 2026-12-07 | E0 | Registro criado. API Gateway e Database per Service implementados no scaffolding; padrões GoF planejados. |
| 2026-12-07 | E2 | Chain of Responsibility em andamento: elo JWT do Go (`RequireJWT`) e `Chain` no `auth`. `RequestID` e `AccessLog` ficam para o E3. |
| 2026-12-07 | E3 | Chain of Responsibility implementado (HTTP) nos três serviços: `RequestID → AccessLog → JWT → rota`, com gravação em `audit.access_log` (fila assíncrona, best-effort) e no stdout. Interceptors gRPC ficam para o E6. |
