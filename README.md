# offline-first-microservices

> Estudo de caso de arquitetura **offline-first** com **microsserviços poliglotas** (Go, Java e Python), aplicado ao **MedicalField**: um prontuário médico de emergência para atendimento pré-hospitalar (SAMU, ambulâncias de rodovia, cenários de desastre).

Projeto desenvolvido como trabalho final da disciplina **Arquiteturas de Software (4815206)** da Univates, semestre 2026/B.

---

## Sumário

- [O problema](#o-problema)
- [Visão geral da arquitetura](#visão-geral-da-arquitetura)
- [Stack](#stack)
- [Estrutura do repositório](#estrutura-do-repositório)
- [Microsserviços](#microsserviços)
- [Aplicações (GUI)](#aplicações-gui)
- [Comunicação](#comunicação)
- [Autenticação](#autenticação)
- [Auditoria e logs de acesso](#auditoria-e-logs-de-acesso)
- [Persistência](#persistência)
- [Sincronização offline](#sincronização-offline)
- [Padrões de projeto](#padrões-de-projeto)
- [Como executar](#como-executar)
- [Deploy na VM](#deploy-na-vm)
- [Roteiro de testes](#roteiro-de-testes)
- [Decisões de arquitetura](#decisões-de-arquitetura)

---

## O problema

Equipes de resgate prestam atendimento em locais onde a conexão com a internet é instável ou não existe. Durante o atendimento, é preciso registrar na hora os sinais vitais, a Escala de Glasgow, a triagem (Manchester / START) e os medicamentos administrados, tanto para evitar erros de medicação quanto para garantir a continuidade do cuidado na chegada ao hospital.

Por isso o dispositivo do socorrista precisa **funcionar 100% offline** e **sincronizar** com o servidor central quando o sinal voltar, com **idempotência** e **rastreabilidade auditável**.

---

## Visão geral da arquitetura

```mermaid
flowchart LR
    subgraph Campo["Dispositivo do socorrista"]
        CLIENT["client<br/>(GUI offline-first)"]
        LOCALDB[("Banco local<br/>embarcado")]
        CLIENT --- LOCALDB
    end

    subgraph VM["VM Univates — Docker Compose"]
        GW["gateway<br/>Nginx :80"]
        ADMIN["admin<br/>(React)"]
        AUTH["auth<br/>Go"]
        CLIN["clinical<br/>Java / Spring Boot"]
        DOC["document<br/>Python / FastAPI"]
        PG[("PostgreSQL<br/>schemas: auth, clinical, audit")]
        MAIL["Mailpit<br/>(SMTP de teste)"]

        GW --> ADMIN
        GW -->|/auth/*| AUTH
        GW -->|/pessoa /prontuario<br/>/atendimento /medicamento| CLIN
        GW -->|/ficha/* /log| DOC
        DOC -->|REST interno| CLIN
        DOC --> MAIL
        AUTH --> PG
        CLIN --> PG
        DOC --> PG
    end

    CLIENT -->|REST / HTTP| GW
    BROWSER["Navegador"] -->|HTTP| GW
```

Versão em imagem: [docs/arquitetura.png](docs/arquitetura.png) (gerada de [docs/arquitetura.mmd](docs/arquitetura.mmd)).

Princípios:

- **Ponto de entrada único:** os GUIs e o Postman falam só com o **API Gateway** (Nginx). Os serviços e o banco não ficam expostos para fora da rede Docker.
- **REST em tudo:** os clientes usam REST/JSON pelo gateway, e a única chamada entre serviços (document → clinical) também é REST, direto pela rede Docker, numa rota interna que o gateway não expõe.
- **Independência em tempo de execução:** cada serviço é um processo e um contêiner próprio, com um schema próprio no banco.
- **Auditoria em todas as camadas:** todos os serviços registram cada requisição num formato único.

---

## Stack

| Componente | Tecnologia | Papel |
|---|---|---|
| `auth` | **Go** (net/http da stdlib, golang-jwt, bcrypt, pgx) | Autenticação e emissão de JWT |
| `clinical` | **Java 21 / Spring Boot** (Spring MVC, JDBC com `JdbcClient`, java-jwt) | Domínio clínico e sincronização |
| `document` | **Python / FastAPI** (ReportLab, httpx, smtplib) | Ficha de atendimento em PDF, e-mail, logs offline |
| `gateway` | **Nginx** | API Gateway / proxy reverso |
| `admin` | **React + TypeScript + Vite** | Portal administrativo (web) |
| `client` | **PWA: React + TypeScript + Vite** (vite-plugin-pwa / Workbox) | Aplicação do socorrista, offline-first |
| Interface (`packages/ui`) | **Tailwind CSS v4 + shadcn/ui** (Radix, lucide-react) | Design system e layout ERP compartilhados pelos dois apps |
| Banco central | **PostgreSQL 16** | Prontuários, atendimentos, auditoria |
| Banco local | **IndexedDB** via **Dexie.js** | Gravação offline no cliente |
| E-mail (dev) | **Mailpit** | Captura dos e-mails enviados, com interface web |
| Infraestrutura | **Docker + Docker Compose** | Execução na VM da Univates |

---

## Estrutura do repositório

Monorepo com o backend em `services/`, as interfaces em `apps/` e o código compartilhado em `packages/`.

> **Convenção de idioma:** o código (identificadores, campos, classes, arquivos, valores de enum, campos do JSON) é sempre em **inglês**. Comentários, documentação e textos exibidos na interface ficam em **português**. As rotas da API seguem os nomes do enunciado (`/pessoa`, `/prontuario`, `/atendimento`...), e as rotas extras usam o mesmo padrão (`/profissional`, `/ficha`).

```
offline-first-microservices/
├── docker-compose.yml
├── .env.example                 # JWT_SECRET, POSTGRES_*, SMTP_* (o .env real NÃO é versionado)
├── README.md
│
├── services/                    # backend: sobe no Docker Compose
│   ├── auth/            # Go
│   │   ├── Dockerfile
│   │   ├── go.mod
│   │   ├── cmd/server/main.go
│   │   └── internal/
│   │       ├── middleware/      # access log + validação JWT
│   │       ├── handler/
│   │       └── repository/
│   │
│   ├── clinical/        # Java / Spring Boot
│   │   ├── Dockerfile           # multi-stage (maven → JRE)
│   │   ├── pom.xml
│   │   └── src/main/java/.../
│   │       ├── filter/          # AccessLogFilter, JwtFilter
│   │       ├── audit/           # destinos do log (Decorator assíncrono + Composite)
│   │       ├── repository/
│   │       └── controller/
│   │
│   └── document/        # Python / FastAPI
│       ├── Dockerfile
│       ├── requirements.txt
│       └── app/
│           ├── middleware/      # access log + validação JWT
│           ├── clinical_client/ # chamada REST ao clinical (Adapter)
│           ├── report/          # geração da ficha (PDF)
│           ├── mail/            # envio por SMTP
│           └── logs/            # logs offline do client (POST /log)
│
├── apps/                        # interfaces gráficas
│   ├── admin/            # React, roda na VM (entra no compose)
│   │   ├── Dockerfile
│   │   └── src/
│   └── client/              # app do socorrista, roda local (fora do compose)
│       ├── README.md
│       └── src/
│           ├── db/              # schema do Dexie (IndexedDB)
│           ├── data/            # Facade de dados para a tela
│           ├── sync/            # Observer (conectividade) e Command (fila de sincronização)
│           └── ui/
│
├── packages/
│   ├── shared/                  # tipos TS, cliente HTTP, validações, auth
│   └── ui/                      # design system: shadcn/ui, tema, layout ERP (sidebar, cabeçalho)
│
├── gateway/
│   ├── nginx.conf
│   ├── Dockerfile               # nginx + Scalar (bundle com versão e checksum fixos)
│   └── docs/index.html          # página /docs (Scalar com os três OpenAPI)
│
├── db/
│   └── init/
│       ├── 01_schemas.sql       # schemas auth, clinical, audit
│       ├── 02_tables.sql
│       └── 03_seed.sql          # profissionais e medicamentos iniciais
│
└── docs/
    ├── arquitetura.png          # gerada de arquitetura.mmd (mermaid-cli)
    ├── arquitetura.mmd
    ├── postman_collection.json
    ├── entregaveis.md           # roadmap E0–E10
    ├── padroes-de-projeto.md    # plano dos padrões (GoF)
    ├── padroes-implementados.md # estado real dos padrões no código
    ├── log-contract.md
    ├── modelagem-db.md
    └── roteiro-testes.md
```

---

## Microsserviços

### `auth` (Go)

Autentica o profissional de saúde (CRM, COREN ou ID de socorrista) e emite o JWT.

| Método | Rota | Autenticada | Ação |
|---|---|---|---|
| POST | `/auth/login` | Não | Autentica e retorna o token |
| GET | `/profissional` | Sim | Lista os profissionais cadastrados |

### `clinical` (Java / Spring Boot)

O núcleo do domínio: pessoas, prontuários, atendimentos, medicamentos e a sincronização offline.

| Método | Rota | Autenticada | Ação |
|---|---|---|---|
| GET | `/medicamento` | Sim | Lista todos os medicamentos |
| POST | `/pessoa` | Sim | Cadastra uma pessoa |
| GET | `/prontuario` | Sim | Lista todos os prontuários |
| GET | `/prontuario/{id}` | Sim | Obtém o prontuário de uma pessoa |
| POST | `/prontuario` | Sim | Cadastra um prontuário |
| GET | `/atendimento` | Sim | Lista todos os atendimentos, do mais recente ao mais antigo (portal) |
| GET | `/atendimento/{id}` | Sim | Lista os atendimentos de uma pessoa |
| POST | `/atendimento` | Sim | Cadastra um atendimento |

Também expõe `GET /interno/ficha/{id}` (atendimento, paciente e prontuário num JSON só), chamada só pelo `document` na rede Docker. O gateway não repassa `/interno`, então ela não é acessível de fora da VM, mas continua exigindo o JWT.

### `document` (Python / FastAPI)

Gera a ficha de atendimento, envia por e-mail e recebe os logs gerados offline.

| Método | Rota | Autenticada | Ação |
|---|---|---|---|
| GET | `/ficha/{id}/pdf` | Sim | Gera e baixa a ficha do atendimento `{id}` em PDF |
| POST | `/ficha/{id}/email` | Sim | Envia a ficha em anexo por e-mail (paciente ou familiar) |
| POST | `/log` | Sim | Recebe os logs de acesso registrados offline no cliente |
| GET | `/log` | Sim | Lista `audit.access_log` para a tela de auditoria do portal (filtros e paginação) |

> **Documentação completa das rotas:** `http://<gateway>/docs`, uma tela [Scalar](https://scalar.com) com os três serviços num seletor no topo. Faça `POST /auth/login` ali mesmo, cole o `access_token` em *Authentication* e teste as rotas protegidas pelo próprio gateway. Cada serviço gera o próprio OpenAPI (`auth`: `internal/apidocs/openapi.json`, escrito à mão; `clinical`: springdoc em `/v3/api-docs`; `document`: FastAPI em `/openapi.json`), e o gateway repassa em `/docs/openapi/{servico}.json`. A coleção do Postman fica em [`docs/postman_collection.json`](docs/postman_collection.json): importe no Postman e rode a coleção inteira (o login guarda o token; mude `baseUrl` para o IP da VM).

---

## Aplicações (GUI)

São duas aplicações separadas, porque têm usuários, contextos e arquiteturas diferentes.

| | `client` | `admin` |
|---|---|---|
| Usuário | Socorrista em campo | Hospital, central ou auditoria |
| Onde roda | Dispositivo do socorrista | VM, servido pelo gateway |
| Conectividade | **Offline-first** | Sempre online |
| Banco | Local, embarcado | Nenhum (consome a API) |
| Escrita | Intensa (atendimentos) | Praticamente só leitura |
| No Docker Compose? | Não | Sim |

Os dois usam o mesmo design system, o pacote [`packages/ui`](packages/ui/README.md) (Tailwind CSS v4 + shadcn/ui): layout ERP com sidebar recolhível (vira gaveta no celular), cabeçalho com a trilha da tela e o menu do usuário, tema claro ou escuro, e a mesma tela de login. O pacote também guarda os rótulos em português dos valores da API (triagem, vias, papéis).

### `client`

- Login, com o token guardado localmente para continuar operando offline
- Download dos dados de apoio (medicamentos, pessoas, prontuários)
- Registro de pessoa, prontuário e atendimento, online ou offline
- Chave **"Simular conectividade (Online / Offline)"**
- Fila de comandos de sincronização (tabela `outbox`), executada automaticamente quando a conexão volta
- Registro local dos logs de acesso, enviados via `POST /log` no sync

> O client **sempre** grava no banco local e enfileira um comando. A chave de simulação é **lógica** e controla o sync: em modo offline nenhuma requisição sai; online, o comando é executado na hora; ao voltar para online, os comandos da fila são executados. Como extra, a perda de rede real (eventos `online`/`offline` do navegador) também é tratada.

### `admin`

- Login
- Listagem dos cadastros de apoio (medicamentos, profissionais)
- Listagem dos prontuários e atendimentos consolidados
- Geração e download da ficha em PDF, e envio por e-mail
- Visualização dos logs de acesso (auditoria)

As inserções de dados de apoio, como novos medicamentos, são feitas direto no banco, conforme o enunciado.

---

## Comunicação

- **Externa (GUIs e Postman → backend):** REST/JSON, sempre pelo gateway em `http://<ip-da-vm>/`.
- **Interna (Document → Clinical):** REST, pela rede Docker, em `GET http://clinical:8080/interno/ficha/{id}`. O `document` repassa o JWT do profissional e o `X-Request-ID`, então o `clinical` valida o token de novo e as duas pontas gravam o mesmo `request_id` na auditoria. Clinical fora do ar vira 503 no `document`; atendimento inexistente, 404.

- Os serviços se encontram pelo **nome do serviço no Compose** (`http://clinical:8080`), sem IP fixo.
- Só o **gateway** (porta 80) e a interface do **Mailpit** (porta 8025) são expostos para fora da VM.

---

## Autenticação

- O `auth` emite um **JWT HS256** com o registro do profissional em `sub` (CRM, COREN ou ID de socorrista), `role`, `name`, `registration_type`, `iss = "medicalfield-auth"` e `exp`. Quem valida aceita **só HS256**, exige o issuer e o `exp`, e rejeita `alg: none`.
- **Cada serviço valida o token sozinho**, com a mesma chave (`JWT_SECRET`), sem consultar o `auth` a cada requisição. Isso evita que o Auth vire um gargalo ou um ponto único de falha.
- Todas as rotas exigem token, com exceção de `POST /auth/login`.
- Na chamada interna (document → clinical), o document repassa o mesmo `Authorization: Bearer ...` recebido, e o clinical valida como em qualquer outra rota.
- No `clinical`, a validação usa filtros próprios (`OncePerRequestFilter`), sem Spring Security, na mesma ordem dos outros serviços.
- **Validade:** 12 h (um turno, `JWT_TTL_HOURS`), sem refresh token. Offline, o client não valida o token: guarda o perfil do profissional e só usa o token no sync. Se ele tiver vencido, o client pede login de novo **sem mexer na fila**. Risco aceito: um dispositivo perdido fica com um token válido por até 12 h.

---

## Auditoria e logs de acesso

Atende ao requisito de rastreabilidade (LGPD e regulamentações de saúde).

**Um middleware por serviço**, cada um na sua linguagem:

| Serviço | Implementação |
|---|---|
| auth (Go) | wrapper de `http.Handler` |
| clinical (Java) | `OncePerRequestFilter` |
| document (Python) | `@app.middleware("http")` |

**Contrato único de log** (detalhado em `docs/log-contract.md`):

```json
{
  "timestamp": "2026-11-29T17:00:00.000Z",
  "service": "clinical",
  "source": "server",
  "ip": "10.0.0.15",
  "professional_id": "CRM12345",
  "method": "POST",
  "route": "/atendimento",
  "status": 201,
  "duration_ms": 42,
  "request_id": "6f1c2c1e-..."
}
```

Como os logs são unificados:

1. **Destino único:** todos os serviços gravam na tabela `audit.access_log` do PostgreSQL.
2. **Correlação:** o header `X-Request-ID` é lido ou gerado pelo middleware e repassado na chamada interna document → clinical, no mesmo header.
3. **Logs do cliente offline:** são guardados no banco local e enviados via `POST /log`. Entram na mesma tabela com `source = "client"`.
4. **Requisições não autenticadas também são registradas** (por exemplo, 401 com `professional_id = null`).
5. **Extra:** cada serviço também imprime o log em JSON no stdout, para acompanhar ao vivo com `docker compose logs -f`.

---

## Persistência

**Servidor central:** um contêiner PostgreSQL com **um schema por serviço**, para manter cada serviço dono dos seus dados.

| Schema | Dono | Conteúdo |
|---|---|---|
| `auth` | auth | profissionais, credenciais |
| `clinical` | clinical | pessoas, prontuários, atendimentos, avaliações (sinais vitais e Glasgow), medicações administradas, medicamentos |
| `audit` | compartilhado (só inserção) | `access_log` |

**Cliente:** banco local embarcado no navegador (**IndexedDB**, acessado via **Dexie.js**), com as mesmas entidades clínicas e mais a tabela `outbox`. Um *service worker* mantém a interface em cache, então o app abre mesmo sem conexão.

A modelagem completa fica em `docs/modelagem-db.md`.

---

## Sincronização offline

A sincronização fica **no client**. O backend não tem rota de sync: o client reenvia, na ordem, as mesmas requisições que faria online, para as rotas REST que já existem.

1. **IDs gerados no cliente:** todo registro criado no dispositivo recebe um **UUID**, enviado no `id` de `POST /pessoa`, `/prontuario` e `/atendimento`. Se a requisição chegou mas a resposta se perdeu, o reenvio responde **409** (id já existe), e o client trata como "já foi". Reenviar a fila **não duplica** os dados (**idempotência**).
2. **Validação antes de gravar:** a fachada do client valida com as mesmas regras do `clinical` (`packages/shared/src/validation.ts`, espelho de `domain/New*.java`) e recusa o registro, com o erro no campo, antes de gravar. No sync, um 4xx de validação ficaria escondido na fila; assim ele não chega a entrar. Mudou uma regra no `clinical`? Mude a validação do shared junto.
3. **Command:** toda gravação local gera, na mesma transação, um comando na fila `outbox` (`seq`, `operation`, `entity`, `entityId`, `payload`, `createdAt`, `status`, `attempts`). O `seq` garante a ordem pessoa → prontuário → atendimento.
4. **Observer:** a interface e o motor de sync observam o estado da conectividade. Na transição offline → online, o sync executa a fila; um novo aviso durante o envio não inicia outro sync.
5. **Só inserção, sem conflito:** a API só cria registros (como pede o enunciado). O atendimento, as avaliações (sinais vitais, Glasgow) e as medicações administradas são imutáveis: uma correção é um registro novo que aponta para o anterior (`corrects_id`), como se faz em prontuário (Resolução CFM 1.638/2002). Sem alteração, não há conflito para resolver.
6. **Desfecho por resposta:** 2xx ou 409 tira o comando da fila; 4xx de validação (só se as regras divergirem) marca como falho (não trava a fila); erro de rede ou 5xx mantém para a próxima tentativa; 401 pede login de novo sem mexer na fila.
7. **Dados de apoio:** no sync, o client baixa `GET /medicamento`, `GET /prontuario` e `GET /atendimento` (por exemplo, medicamentos inseridos direto no banco).

---

## Padrões de projeto

Seis padrões do catálogo GoF ([Refactoring.Guru](https://refactoring.guru/design-patterns/catalog)):

| Padrão | Onde | O que resolve |
|---|---|---|
| **Chain of Responsibility** | `middleware/` (Go, Python), `filter/` (Java) | Etapas access log → JWT → rota em cada serviço, e qualquer etapa pode barrar a requisição |
| **Decorator** | `services/clinical/.../audit/AsyncAccessLogSink`, `services/document/app/audit/sinks.py` (`AsyncSink`) | Põe a gravação do log de acesso no banco numa fila assíncrona sem mudar o INSERT: a requisição nunca espera a auditoria |
| **Adapter** | `services/document/app/clinical_client` | Traduz o JSON da rota interna do clinical para os tipos que o gerador de PDF usa |
| **Observer** | `apps/client/src/sync` | A mudança de conexão avisa a tela e dispara o sync |
| **Command** | `apps/client/src/sync/commands` | Cada operação offline vira um objeto na fila (tabela `outbox`), executado no sync |
| **Facade** | `apps/client/src/data` | A tela chama um método só, e o banco local, a fila e o sync ficam escondidos |

- **Plano e justificativas:** [docs/padroes-de-projeto.md](docs/padroes-de-projeto.md)
- **Estado da implementação**, atualizado a cada entregável: [docs/padroes-implementados.md](docs/padroes-implementados.md)

API Gateway e Database per Service são padrões de arquitetura (fora do catálogo) e aparecem nas [Decisões de arquitetura](#decisões-de-arquitetura).

---

## Como executar

### Pré-requisitos

- Docker e Docker Compose
- Node.js (para rodar o `client` localmente)

### Backend e portal (VM)

```bash
git clone https://github.com/<usuario>/offline-first-microservices.git
cd offline-first-microservices
cp .env.example .env          # ajuste JWT_SECRET, senhas e SMTP
docker compose up --build -d
```

Passo a passo da VM (firewall, health, reset do banco): [Deploy na VM](#deploy-na-vm).

| Recurso | URL |
|---|---|
| API (gateway) | `http://<ip-da-vm>/` |
| Portal administrativo | `http://<ip-da-vm>/` |
| Mailpit (e-mails enviados) | `http://<ip-da-vm>:8025` |

Logs ao vivo de todos os serviços:

```bash
docker compose logs -f auth clinical document
```

Inserir dados direto no banco (passo 9 do roteiro):

```bash
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

Coleção do Postman pela linha de comando (newman em Docker, com o stack no ar):

```bash
docker run --rm --network host -v "$PWD/docs":/etc/newman postman/newman run postman_collection.json
# em outra máquina: --env-var baseUrl=http://<ip-da-vm> --env-var mailpitUrl=http://<ip-da-vm>:8025
```

### Testes automatizados

Os testes de unidade não precisam do banco. Os de integração usam o Postgres do compose e rodam na rede `medicalfield-net`, porque o banco não fica exposto. Com o `.env` carregado (`set -a; . ./.env; set +a`):

```bash
# auth (Go): unidade; integração com -tags integration
cd services/auth && go test ./...
docker run --rm --network medicalfield-net -v "$PWD":/src -w /src \
  -e DATABASE_URL="postgres://$POSTGRES_USER:$POSTGRES_PASSWORD@postgres:5432/$POSTGRES_DB" \
  golang:1.27 go test -race -tags integration ./...

# clinical (Java): sem IT_DATABASE_URL, o ClinicalApiIntegrationTest é pulado
docker run --rm --network medicalfield-net -v "$PWD/services/clinical":/src -v m2cache:/root/.m2 -w /src \
  -e IT_DATABASE_URL="jdbc:postgresql://postgres:5432/$POSTGRES_DB" \
  -e IT_DATABASE_USER="$POSTGRES_USER" -e IT_DATABASE_PASSWORD="$POSTGRES_PASSWORD" \
  maven:3.9-eclipse-temurin-21 mvn -B test

# document (Python): sem IT_DATABASE_URL, o teste de integração é pulado
docker run --rm --network medicalfield-net -v "$PWD/services/document":/src -w /src \
  -e IT_DATABASE_URL="postgresql://$POSTGRES_USER:$POSTGRES_PASSWORD@postgres:5432/$POSTGRES_DB" \
  python:3.13-slim sh -c "pip install -q -r requirements-dev.txt && python -m pytest -q"
```

> Depois de `docker compose up --build` de um serviço só, reinicie o gateway (`docker compose restart gateway`): o Nginx resolve os nomes dos upstreams na partida e continua mandando para o IP do contêiner antigo (502).

### Cliente (dispositivo do socorrista)

Instruções em [`apps/client/README.md`](apps/client/README.md). O cliente precisa apontar para o gateway pela variável `API_BASE_URL=http://<ip-da-vm>`.

---

## Deploy na VM

Na VM da Univates (Linux), com acesso SSH:

1. **Pré-requisitos:** Docker Engine com o plugin compose (`docker compose version`) e git.
2. **Código e segredos:**

   ```bash
   git clone https://github.com/<usuario>/offline-first-microservices.git
   cd offline-first-microservices
   cp .env.example .env
   ```

   No `.env`: troque `POSTGRES_PASSWORD` e `JWT_SECRET` (`openssl rand -base64 48`) e descomente `COMPOSE_FILE=docker-compose.yml`.
   Essa linha faz o compose ignorar o `docker-compose.override.yml`, que é só de desenvolvimento (publica o Postgres na porta 5432 do host). Sem ela, use `docker compose -f docker-compose.yml ...` em todos os comandos.
3. **Subir:** `docker compose up -d --build` (a primeira vez demora: compila Go, Java e o portal). Todos os serviços têm `restart: unless-stopped`, então voltam sozinhos depois de um reboot da VM.
4. **Firewall:** liberar a entrada TCP **80** (gateway: API, portal e `/docs`) e **8025** (Mailpit). Ex.: `sudo ufw allow 80/tcp && sudo ufw allow 8025/tcp`. Nenhuma outra porta é publicada.
5. **Conferir:**

   ```bash
   docker compose ps                     # todos "Up" (postgres "healthy")
   curl http://localhost/health/auth http://localhost/health/clinical http://localhost/health/document
   ```

   De fora: `http://<ip-da-vm>/` (portal), `http://<ip-da-vm>/docs` (Scalar) e `http://<ip-da-vm>:8025` (Mailpit). A coleção do Postman roda contra a VM com `baseUrl=http://<ip-da-vm>`.
6. **Zerar o banco** (volta só para o seed; apaga tudo que foi cadastrado):

   ```bash
   docker compose down -v && docker compose up -d --build
   ```

7. **Atualizar o código:** `git pull && docker compose up -d --build` (e `docker compose restart gateway` se algum serviço for recriado sozinho).

O client não vai para a VM: roda no notebook com `API_BASE_URL=http://<ip-da-vm>` ([apps/client/README.md](apps/client/README.md)).

> As senhas do seed (`db/init/03_seed.sql`) são de desenvolvimento e ficam no repositório. Na VM elas servem para a demonstração; não use a VM com dados reais.

---

## Roteiro de testes

| # | Aplicação | Ação |
|---|---|---|
| 1 | Portal | Autenticar |
| 2 | Portal | Listar cadastros |
| 3 | Portal | Listar prontuários |
| 4 | Portal | Listar atendimentos |
| 5 | Cliente | Autenticar |
| 6 | Cliente | Sincronizar dados a partir do Portal (receber dados) |
| 7 | Cliente | **Online:** registrar um atendimento |
| 8 | Portal | Listar atendimentos: visualizar o atendimento registrado |
| 9 | Banco | Inserir novos medicamentos direto no banco |
| 10 | Portal | Listar atendimentos |
| 11 | Cliente | Sincronizar dados a partir do Portal (receber dados) |
| 12 | Cliente | **Offline:** criar pessoa, criar prontuário, registrar atendimento |
| 13 | Portal | Listar prontuários e atendimentos: o cadastro novo **não** deve aparecer |
| 14 | Cliente | **Online:** sincronizar dados para o Portal |
| 15 | Portal | Listar prontuários e atendimentos: o cadastro novo **deve** aparecer |
| 16 | Portal | Gerar a ficha de atendimento (PDF) |
| 17 | Portal / Mailpit | Mostrar o e-mail enviado com a ficha em anexo |

O detalhamento de cada passo (cliques, comando do passo 9, resultado esperado e problemas comuns) fica em [docs/roteiro-testes.md](docs/roteiro-testes.md).

---

## Decisões de arquitetura

| # | Decisão | Justificativa |
|---|---|---|
| 1 | **3 microsserviços por responsabilidade de negócio** (Auth, Clinical, Document) | A divisão segue os contextos do domínio, e não as tabelas do banco. O Document é periférico: se cair, o atendimento continua. |
| 2 | **Go, Java e Python** | Atende ao requisito poliglota, com cada linguagem onde é mais forte: Go para um serviço leve e muito acessado, Java para o domínio rico em padrões, Python para PDF e e-mail. |
| 3 | **Docker Compose** | Uma execução reproduzível na VM com um único comando, sem instalar runtimes manualmente. |
| 4 | **Monorepo** (`services/`, `apps/`, `packages/`) | Entrega única, contratos compartilhados (tipos, log) e documentação centralizada. A independência entre os serviços é garantida em tempo de execução, não pela estrutura de repositórios. |
| 5 | **API Gateway com Nginx** | Ponto de entrada único, sem CORS, serviços internos protegidos. |
| 6 | **REST também na chamada interna** (gRPC descartado) | Só existe uma chamada entre serviços (document → clinical, para montar a ficha). REST reaproveita o filtro de JWT, a auditoria, o OpenAPI e os testes que o clinical já tem; gRPC traria proto, geração de código em duas linguagens, uma segunda porta e interceptors só para essa chamada. O contrato fica tipado dos dois lados: records no clinical e um Adapter com dataclasses no document. |
| 7 | **JWT validado localmente em cada serviço** | Sem dependência síncrona do Auth em cada requisição. |
| 8 | **Middleware de log em cada serviço + tabela única de auditoria** | Exigência do enunciado. O contrato único e o `request_id` permitem rastrear uma operação de ponta a ponta. |
| 9 | **Um PostgreSQL com um schema por serviço** (*Database per Service* lógico) | Isolamento lógico dos dados sem o custo operacional de vários bancos. |
| 10 | **Admin e cliente como aplicações separadas** | Usuários e arquiteturas opostos (online × offline-first), menor privilégio no dispositivo de campo, e a separação deixa clara a prova da sincronização (passos 13 e 15). |
| 11 | **Sincronização no client, sobre a API REST** (sem rota de sync no backend) | O enunciado só pede criação de registros, então não há conflito a resolver no servidor. Com UUID gerado no client e 409 para id repetido, reenviar a fila já é idempotente. Um `/sync` no backend (lote, controle de versão, resolução de conflitos) foi implementado e removido: resolvia um problema que o projeto não tem. |
| 12 | **Mailpit no ambiente de desenvolvimento** | Demonstra o envio de e-mail sem depender de um provedor externo. |
| 13 | **Cliente como PWA (React + Dexie/IndexedDB)** | Menor risco técnico na apresentação (roda no navegador do notebook ou do celular), funciona offline via service worker, pode ser instalado como app e reaproveita a stack e o código do `admin` (React + TypeScript, `packages/shared`). |
| 14 | **JDBC explícito (`JdbcClient`) no `clinical`, sem JPA** | As tabelas usam `text[]`, colunas geradas e entidades imutáveis. SQL explícito deixa isso visível e testável, sem mapear o modelo do Hibernate. |

### Decisões pendentes

Nenhuma decisão de arquitetura pendente. Detalhes de implementação (bibliotecas específicas, modelagem detalhada) são registrados em `docs/` conforme forem definidos.

---

<sub>Desenvolvido como trabalho final da disciplina Arquiteturas de Software — Univates, 2026/B.</sub>
