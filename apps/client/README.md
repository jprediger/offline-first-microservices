# client: app do socorrista (PWA offline-first)

Roda **fora** do Docker Compose, no notebook ou no dispositivo do socorrista.

## Pré-requisitos

- Node.js 22+
- O backend no ar (localmente com `docker compose up`, ou na VM)

## Executar

Na raiz do repositório:

```bash
npm install
API_BASE_URL=http://<ip-da-vm> npm run dev:client      # http://localhost:5173
```

No PowerShell:

```powershell
$env:API_BASE_URL="http://<ip-da-vm>"; npm run dev:client
```

Sem `API_BASE_URL`, o padrão é `http://localhost` (backend local).

### Build de produção (com service worker)

```bash
npm run build -w @medicalfield/client
API_BASE_URL=http://<ip-da-vm> npm run preview -w @medicalfield/client   # http://localhost:4173
```

Use o `preview` para demonstrar o modo offline: o service worker só é ativado no build de produção.

## Como a API é acessada

O navegador fala **só com `localhost`**. O servidor do Vite (`dev` e `preview`) repassa as rotas da API
(`/auth`, `/pessoa`, `/log`...) para `API_BASE_URL`. Assim não há chamadas cross-origin, e o
gateway não precisa de CORS.

> O service worker e `crypto.randomUUID()` exigem contexto seguro (HTTPS ou `localhost`). Por isso,
> a demonstração deve abrir o client em `localhost`, e não pelo IP da máquina.

## Estrutura

```
src/
├── db/database.ts           # Dexie (IndexedDB): pessoas, prontuários, atendimentos, medicamentos, logs e outbox
├── data/clinical-facade.ts  # Facade: o que as telas chamam (grava local + comando na outbox, numa transação)
├── sync/
│   ├── connectivity.ts      # Observer: rede real + chave "Simular conectividade"
│   ├── commands.ts          # Command: um comando por POST, reconstruído da linha da outbox
│   └── sync-engine.ts       # invoker: envia a fila, baixa os dados de apoio e envia os logs (POST /log)
├── ui/                      # telas React (login, pessoa, prontuário, atendimento, fila)
└── main.tsx                 # monta monitor, engine e fachada
test/                        # vitest + fake-indexeddb
```

O cliente HTTP, as rotas da API, os tipos e a sessão (token no `localStorage`) ficam em `packages/shared`.

## Como funciona o offline

- **Login** precisa de rede uma vez; o token fica no `localStorage`, então recarregar a página offline abre o app direto (até o token vencer, 12 h por padrão).
- **Gravação:** toda tela grava no IndexedDB e enfileira o `POST` na `outbox`. Online, o sync sai na hora; offline, espera.
- **Validação:** antes de gravar, a fachada aplica as regras do servidor (`validation.ts` do shared). Dado inválido não entra na fila: a tela mostra o erro no campo.
- **Sync** (na volta para online, ao gravar, ou em "Sincronizar agora"): reenvia a fila em ordem com o UUID do client (2xx ou 409 = feito; outro 4xx = falho, segue; rede ou 5xx = para e tenta de novo sozinho a cada 10 s; 401 = pede login, fila intacta), baixa `GET /medicamento`, `/prontuario` e `/atendimento` e envia os logs locais em `POST /log`.
- **Dependências:** prontuário e atendimento só saem depois que a pessoa deles saiu da fila. Se a pessoa falhou, eles esperam ("aguardando a pessoa ser sincronizada") e saem junto quando ela for reenviada.
- **Várias abas:** o ciclo de sync roda sob uma trava (Web Locks), então duas abas abertas nunca enviam a fila ao mesmo tempo.
- **"Simular conectividade"** desmarcada força o modo offline: nenhuma requisição sai, e um envio em andamento é abortado.

## Testes

```bash
npm test -w @medicalfield/client
```
