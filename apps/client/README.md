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
(`/auth`, `/pessoa`, `/sync`, `/log`...) para `API_BASE_URL`. Assim não há chamadas cross-origin, e o
gateway não precisa de CORS.

> O service worker e `crypto.randomUUID()` exigem contexto seguro (HTTPS ou `localhost`). Por isso,
> a demonstração deve abrir o client em `localhost`, e não pelo IP da máquina.

## Estrutura

```
src/
├── db/      # Dexie (IndexedDB) e repositórios locais
├── sync/    # outbox e estado de conectividade
└── ui/      # telas React
```
