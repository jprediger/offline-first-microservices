# Contrato de log de acesso

Formato único do log de acesso dos três serviços (auth em Go, clinical em Java, document em Python). Todo registro vai para **dois destinos**:

1. **`audit.access_log`** no PostgreSQL: o destino oficial da auditoria.
2. **stdout**, uma linha JSON por requisição, para acompanhar ao vivo com `docker compose logs -f auth clinical document`.

## Campos

| Campo | Tipo JSON | Coluna | Regra |
|---|---|---|---|
| `timestamp` | string | `timestamp` (`timestamptz`) | Início da requisição, ISO 8601 em **UTC com milissegundos**: `2026-11-29T17:00:00.000Z`. Nos logs do client, o horário do dispositivo |
| `service` | string | `service` | `auth`, `clinical` ou `document` |
| `source` | string | `source` | `server` (middleware do serviço) ou `client` (log offline recebido via `POST /log`) |
| `ip` | string \| null | `ip` | `X-Real-IP` (definido pelo gateway), senão o primeiro IP do `X-Forwarded-For`, senão o endereço da conexão |
| `professional_id` | string \| null | `professional_id` | `sub` do JWT (registro do profissional: `CRM12345`). **`null` quando a requisição não foi autenticada**, inclusive nos 401 |
| `method` | string | `method` | Método HTTP (`GET`, `POST`...) |
| `route` | string | `route` | Caminho **sem a query string**: `/prontuario/0b9c...` |
| `status` | number \| null | `status` | Status HTTP enviado ao cliente. Exceção não tratada na rota conta como `500`. Nos logs do client, `null` quando a requisição não teve resposta |
| `duration_ms` | number \| null | `duration_ms` | Duração em milissegundos inteiros (`null` nos logs do client sem resposta) |
| `request_id` | string | `request_id` | Ver [Correlação](#correlação) |

Exemplo (o que aparece no stdout):

```json
{"timestamp":"2026-11-29T17:00:00.000Z","service":"clinical","source":"server","ip":"10.0.0.15","professional_id":"CRM12345","method":"POST","route":"/atendimento","status":201,"duration_ms":42,"request_id":"6f1c2c1e-8c1d-4a52-9d1e-1b5a3c2d4e5f"}
```

A coluna `received_at` (preenchida pelo banco) não faz parte do contrato: ela diz quando o registro chegou, o que difere do `timestamp` nos logs enviados pelo client offline.

## Correlação

- O gateway sempre manda o `X-Request-ID`: reaproveita o do cliente ou gera um novo.
- O primeiro elo de cada serviço (`RequestID`) reaproveita o header se ele for **seguro**: 1 a 128 caracteres entre `A-Z a-z 0-9 - _ . :`. Senão, gera um UUID v4. O valor vem de fora e vai para log e header, então nada de espaço, quebra de linha ou caractere de controle.
- O `request_id` é devolvido no header `X-Request-ID` da resposta.
- Na chamada interna document → clinical (`GET /interno/ficha/{id}`, E6) ele vai no mesmo header `X-Request-ID`, e as duas pontas gravam o mesmo valor.

## Ordem da cadeia

```
RequestID → AccessLog → JWT → rota
```

O AccessLog fica **antes** do JWT: assim os 401 também entram na auditoria, com `professional_id = null`. O JWT grava o profissional num lugar que o AccessLog lê na volta da requisição:

| Serviço | Onde o JWT grava | Onde o AccessLog lê |
|---|---|---|
| auth (Go) | `*AuthInfo` criado pelo AccessLog no `context.Context` | o mesmo ponteiro, depois de `next.ServeHTTP` |
| clinical (Java) | atributo da requisição (`AuthenticatedProfessional.ATTRIBUTE`) | `request.getAttribute(...)` no `finally` do filtro |
| document (Python) | `request.state.professional_id` (dicionário `scope["state"]`) | `scope["state"]` no fim do middleware ASGI |

## Regras

- **Best-effort.** Falha ao gravar no banco não pode falhar a requisição nem mudar a resposta. O erro vai para o log do serviço, e a linha no stdout continua valendo.
- **LGPD.** Nada de corpo de requisição, query string, header `Authorization` ou dado de paciente no log. O caminho pode ter o UUID de uma pessoa, que não a identifica fora do sistema.
- **Só inserção.** `audit.access_log` tem triggers que barram `UPDATE`, `DELETE` e `TRUNCATE`.
- **Rotas públicas também são registradas** (`/health`, `POST /auth/login`), assim como 404 e 405.
- **Logs do client (`POST /log`).** O client manda `timestamp`, `service`, `method`, `route`, `status`, `duration_ms` e `request_id`; o document preenche `source = "client"`, o `professional_id` do token e o `ip` de quem enviou o lote, e corta a query string da rota. O `request_id` é obrigatório e torna o envio idempotente: um registro `client` com o mesmo `request_id` não é gravado de novo (checagem sob advisory lock, porque a tabela não tem índice único). Ao contrário do log do servidor, aqui a gravação **não** é best-effort: banco fora do ar responde 503, e o client mantém os logs para o próximo sync.
  - **Decisão: o `professional_id` vem sempre do token de quem envia o lote**, nunca do client. Limitação aceita: Se dois profissionais usarem o mesmo dispositivo offline (o token vence, outro faz login, e a fila fica), os logs do primeiro saem com o registro do segundo. Aceitar o `professional_id` do client evitaria isso, mas deixaria um profissional autenticado gravar logs em nome de outro, e a auditoria precisa ser confiável.

## Implementações

| Serviço | Elos | Destinos |
|---|---|---|
| auth (Go) | [requestid.go](../services/auth/internal/middleware/requestid.go), [accesslog.go](../services/auth/internal/middleware/accesslog.go), [jwt.go](../services/auth/internal/middleware/jwt.go) | [audit](../services/auth/internal/audit/): `WriterSink` (stdout) e `PostgresSink` (fila assíncrona; descarta se encher) |
| clinical (Java) | [filter/](../services/clinical/src/main/java/br/univates/medicalfield/clinical/filter/): `RequestIdFilter`, `AccessLogFilter`, `JwtFilter` | [audit/](../services/clinical/src/main/java/br/univates/medicalfield/clinical/audit/): `StdoutAccessLogSink` e `JdbcAccessLogSink` |
| document (Python) | [middleware/](../services/document/app/middleware/): `RequestIdMiddleware`, `AccessLogMiddleware`; JWT como dependência `current_professional` | [audit/](../services/document/app/audit/): `StdoutSink` e `PostgresSink` |

## Como conferir

```sql
SELECT "timestamp", service, professional_id, method, route, status, request_id
FROM audit.access_log ORDER BY id DESC LIMIT 20;
```
