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
| 1 | [Chain of Responsibility](#1-chain-of-responsibility) | Comportamental | E3 | Planejado | `services/*/middleware`, `clinical/filter` |
| 2 | [Strategy](#2-strategy) | Comportamental | E5 | Planejado | `clinical/sync/strategy` |
| 3 | [Adapter](#3-adapter) | Estrutural | E6 / E7 | Planejado | `document/app/grpc_client` |
| 4 | [Observer](#4-observer) | Comportamental | E9 | Planejado | `apps/client/src/sync` |
| 5 | [Command](#5-command) | Comportamental | E9 | Planejado | `apps/client/src/sync/commands` |
| 6 | [Facade](#6-facade) | Estrutural | E9 | Planejado | `apps/client/src/data` |

Padrões de arquitetura (fora do catálogo GoF): veja [o final do documento](#padrões-de-arquitetura).

---

## 1. Chain of Responsibility

**Status:** Planejado · **Entregável:** E3 · **Plano:** [padroes-de-projeto.md §4](padroes-de-projeto.md#4-chain-of-responsibility-pipeline-de-middlewares)

**Problema:** toda requisição passa por `RequestId → AccessLog → JWT → rota`, e qualquer etapa pode barrar a requisição (401).

| Papel | Previsto | Implementado em |
|---|---|---|
| Handler (Go) | `func(http.Handler) http.Handler` em `services/auth/internal/middleware/` | — |
| Handlers concretos (Go) | `RequestID`, `AccessLog`, `JWT` | — |
| Handlers concretos (Java, HTTP) | `RequestIdFilter`, `AccessLogFilter`, `JwtFilter` em `clinical/filter/` | — |
| Handlers concretos (Java, gRPC) | `ServerInterceptor`s em `clinical/grpc/` | — |
| Handlers concretos (Python) | `RequestIdMiddleware`, `AccessLogMiddleware` em `document/app/middleware/`; JWT como dependência `current_professional` | — |

**Como demonstrar:** —
**Testes:** —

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

Nenhum até agora.

---

## Histórico

| Data | Entregável | Mudança |
|---|---|---|
| 2026-12-07 | E0 | Registro criado. API Gateway e Database per Service implementados no scaffolding; padrões GoF planejados. |
