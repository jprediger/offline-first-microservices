# Entregáveis

Quebra do plano do [README](../README.md) em entregas incrementais. Cada entregável termina com algo **executável e demonstrável** e tem um critério de pronto verificável. A ordem respeita as dependências: nada de cliente offline antes de existirem as rotas de criação no clinical, nada de PDF antes de o document conseguir buscar o atendimento no clinical.

```mermaid
flowchart LR
    E0[E0 Scaffolding] --> E1[E1 Banco]
    E1 --> E2[E2 Auth]
    E2 --> E3[E3 Middlewares]
    E3 --> E4[E4 Clinical CRUD]
    E4 --> E6[E6 REST interno]
    E6 --> E7[E7 Document]
    E4 --> E8[E8 Admin]
    E4 --> E9[E9 Client PWA]
    E7 --> E10[E10 Docs + VM]
    E8 --> E10
    E9 --> E10
```

Depois do E4, as trilhas **E9**, **E6→E7** e **E8** podem andar em paralelo.

**Padrões de projeto:** E3 (Chain of Responsibility, Decorator), E6/E7 (Adapter) e E9 (Observer, Command, Facade) implementam os padrões planejados em [padroes-de-projeto.md](padroes-de-projeto.md). Esses entregáveis só ficam prontos quando o [padroes-implementados.md](padroes-implementados.md) estiver atualizado.

---

## E0 — Scaffolding do monorepo

Esqueleto de todos os componentes, sem regra de negócio.

- `docker-compose.yml` com postgres, mailpit, auth, clinical, document, admin e gateway
- `.env.example` completo, `.gitignore`
- `db/init/01_schemas.sql` (schemas `auth`, `clinical`, `audit`)
- `gateway/nginx.conf` com todas as rotas do README já mapeadas
- Cada serviço com Dockerfile e `GET /health`
- `apps/admin` e `apps/client` (Vite + React + TS) e `packages/shared` em npm workspaces

**Pronto quando:** `docker compose up --build` sobe tudo e `GET /health/auth`, `/health/clinical` e `/health/document` respondem 200 pelo gateway; o portal abre em `http://localhost/`; o client roda com `npm run dev -w apps/client`.

## E1 — Modelagem do banco

- `docs/modelagem-db.md` (diagrama ER)
- `db/init/02_tables.sql`: tabelas dos três schemas, incluindo `audit.access_log` conforme o contrato de log
- `db/init/03_seed.sql`: profissionais (senha em bcrypt) e medicamentos
- Colunas de controle nas entidades clínicas: `id UUID` gerado no cliente, `version`, `modified_at`, `modified_by`

**Pronto quando:** `docker compose down -v && docker compose up` recria o banco com seed, e `psql` lista as tabelas.

## E2 — Auth (Go)

- `POST /auth/login` (bcrypt + JWT HS256 com `sub`, `role`, `name`, `registration_type`, `iss`, `exp`)
- `GET /profissional` (autenticada)
- Repository com pgx

**Pronto quando:** login pelo Postman devolve o token, e `/profissional` responde 401 sem token e 200 com token.

## E3 — Middlewares transversais (log + JWT)

- `docs/log-contract.md`
- Middleware de access log + validação de JWT em Go, Java (`OncePerRequestFilter`) e Python (`@app.middleware`)
- Propagação de `X-Request-ID`; gravação em `audit.access_log` e no stdout em JSON
- Requisições 401 também registradas

**Pronto quando:** uma requisição de cada serviço (com e sem token) aparece em `audit.access_log` no formato do contrato.

## E4 — Clinical: domínio e CRUD

- Entidades: pessoa, prontuário, atendimento (sinais vitais, Glasgow, triagem, medicamentos administrados), medicamento
- Rotas `GET/POST` do README, mais `GET /atendimento` (todos os atendimentos, para a listagem do portal)
- `{id}` de `GET /prontuario/{id}` e `GET /atendimento/{id}` é o id da **pessoa**
- Erros no formato `{"error": ...}` (validação com `details`): 400, 404, 409 (só id repetido: o reenvio) e 422 (pessoa ou medicamento inexistente; CPF/CNS de outra pessoa; pessoa que já tem prontuário)

**Pronto quando:** dá para criar pessoa → prontuário → atendimento pelo Postman e listar tudo.

## E5 — Sync no servidor (removido)

> Foi implementado (`POST /sync/push` com lote, controle de versão e resolução de conflitos por Strategy; `GET /sync/pull` incremental) e depois **removido**. O enunciado só pede criação de registros, então não há conflito para o servidor resolver, e reenviar `POST /pessoa`, `/prontuario` e `/atendimento` com o UUID do client já é idempotente (409 = já existe). A sincronização ficou no client (E9). O Strategy saiu da lista de padrões e entrou o **Decorator** (auditoria assíncrona). Ver a decisão 11 do [README](../README.md#decisões-de-arquitetura).

## E6 — Chamada interna Document → Clinical (REST)

> O plano original era gRPC (servidor no clinical em `:9090`, `proto/clinical.proto`, interceptors). Foi descartado para simplificar: é uma chamada só, e REST reaproveita o JWT, a auditoria e o OpenAPI que o clinical já tem. Ver a decisão 6 do [README](../README.md#decisões-de-arquitetura).

- `GET /interno/ficha/{id}` no clinical: atendimento + avaliações + medicações + paciente + prontuário num JSON só; fora do gateway, só na rede Docker
- Adapter HTTP no document (`app/clinical_client`), com timeout e erros traduzidos (404 → atendimento não encontrado; falha de rede ou resposta inesperada → 503)
- Token do profissional e `X-Request-ID` repassados nos headers

**Pronto quando:** o document busca um atendimento completo no clinical e a chamada aparece nos logs dos dois serviços com o mesmo `request_id`.

## E7 — Document: ficha PDF, e-mail e logs offline

- `GET /ficha/{id}/pdf`, `POST /ficha/{id}/email` (Mailpit), `POST /log`

**Pronto quando:** o PDF baixa, o e-mail com o anexo aparece no Mailpit (`:8025`), e os logs enviados entram com `source = "client"`.

## E8 — Admin (portal)

- Login, listagens (medicamentos, profissionais, prontuários, atendimentos), botões de PDF e e-mail, tela de auditoria
- `GET /log` no document (protegida, filtros e paginação) para a tela de auditoria ler `audit.access_log`

**Pronto quando:** os passos 1–4, 8, 10, 13, 15–17 do roteiro funcionam pelo portal.

## E9 — Client PWA (offline-first)

- Dexie/IndexedDB com as entidades + tabela `outbox` + logs locais
- Repository (local × remoto), Outbox, Observer de conectividade, chave "Simular conectividade"
- Service worker (vite-plugin-pwa) e login com token persistido
- Sync no client: a fila `outbox` reenvia, em ordem, `POST /pessoa`, `/prontuario` e `/atendimento` com o UUID do registro (2xx ou 409 = feito; 4xx = falho; rede ou 5xx = tenta de novo); depois baixa os dados de apoio pelos `GET` e envia os logs em `POST /log`

**Pronto quando:** os passos 5–7, 11, 12 e 14 do roteiro funcionam, incluindo recarregar a página em modo offline.

## E10 — Documentação, Postman e deploy na VM

- Documentação das rotas no Scalar do gateway (`/docs`, atualizada junto com cada rota nova ou alterada), `docs/postman_collection.json`
- `docs/roteiro-testes.md`, `docs/arquitetura.png`
- Deploy na VM da Univates e ensaio do roteiro completo (passos 1–17)

**Pronto quando:** o roteiro completo roda na VM do início ao fim sem intervenção manual além da prevista no passo 9.

**Situação:**

- Feito: [postman_collection.json](postman_collection.json) (todas as rotas dos três OpenAPI + pasta do roteiro; passa inteira no newman), [roteiro-testes.md](roteiro-testes.md), [arquitetura.png](arquitetura.png) (fonte em [arquitetura.mmd](arquitetura.mmd)) e a seção [Deploy na VM](../README.md#deploy-na-vm) do README.
- Ensaio local (banco zerado com `docker compose down -v`): passos 1–17 ok.
- Falta: o deploy na VM da Univates e o ensaio lá.

---

## Riscos já identificados

| Risco | Onde pega | Mitigação |
|---|---|---|
| O client roda fora da VM e chama o gateway em outra origem, o que traz CORS de volta | E9 | O servidor do Vite (`dev` e `preview`) faz proxy das rotas da API para `API_BASE_URL`, e o navegador só fala com a própria origem. Já configurado no E0. |
| Service worker só registra em contexto seguro (HTTPS ou `localhost`) | E9 | Demonstrar o client no notebook via `localhost`. Para celular, seria preciso HTTPS (fora do escopo). |
| Rotas da API sem prefixo (`/prontuario`, `/log`) podem colidir com rotas do SPA do admin | E8 | O gateway casa as rotas da API exatamente (`= /log`, `^/pessoa(/\|$)`), e o admin usa rotas de UI distintas (ex.: `/dashboard/...`). |
| Resposta perdida no reenvio da fila (a requisição chegou, a resposta não) | E9 | UUID gerado no client: o reenvio responde 409, e o client trata como sucesso. |
