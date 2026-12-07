# Roteiro de testes (passos 1–17)

Roteiro da apresentação, do portal ao e-mail com a ficha. Cada passo diz **onde** é feito, **o que fazer** e **o que deve aparecer**.

A parte que passa pela API também está automatizada na pasta *Roteiro (backend, passos 1–17)* da coleção do Postman ([postman_collection.json](postman_collection.json)).

## Pré-requisitos

1. **VM no ar**, com o backend e o portal (veja [Deploy na VM](../README.md#deploy-na-vm)):

   ```bash
   docker compose up -d --build
   curl http://<ip-da-vm>/health/auth http://<ip-da-vm>/health/clinical http://<ip-da-vm>/health/document
   ```

   Para começar do zero (só o seed), antes: `docker compose down -v`.

2. **Client no notebook**, com build de produção (o service worker só existe no build) apontando para a VM:

   ```bash
   npm install
   npm run build -w @medicalfield/client
   API_BASE_URL=http://<ip-da-vm> npm run preview -w @medicalfield/client    # http://localhost:4173
   ```

   No PowerShell: `$env:API_BASE_URL="http://<ip-da-vm>"; npm run preview -w @medicalfield/client`.
   Abra o client em `http://localhost:4173` (não pelo IP do notebook: o service worker exige `localhost` ou HTTPS).

3. **Abas abertas** no navegador: portal `http://<ip-da-vm>/`, client `http://localhost:4173` e Mailpit `http://<ip-da-vm>:8025`.

4. **Usuários do seed** (senha de desenvolvimento em `db/init/03_seed.sql`): `ADM0001` (Central de Regulação) no portal e `RES0001` (socorrista) no client.

## Passos

| # | Onde | O que fazer | Resultado esperado |
|---|---|---|---|
| 1 | Portal | Abrir `http://<ip-da-vm>/`, informar `ADM0001` e a senha, clicar em **Entrar** | Abre a tela **Atendimentos**, com "Central de Regulação (ADM0001)" no topo |
| 2 | Portal | Clicar em **Medicamentos** e depois em **Profissionais** | 13 medicamentos do seed; 4 profissionais (ADM0001, CRM12345, COREN54321, RES0001) |
| 3 | Portal | Clicar em **Prontuários** | 3 prontuários do seed (Juliana Alves, Marcos Pereira, Não identificado) |
| 4 | Portal | Clicar em **Atendimentos** | 3 atendimentos do seed, do mais recente ao mais antigo |
| 5 | Cliente | Em `http://localhost:4173`, informar `RES0001` e a senha, clicar em **Entrar** | Abre o app com "Socorrista Bruno Lima (RES0001)" e **● Online** |
| 6 | Cliente | Clicar em **Fila de sincronização** → **Sincronizar agora** (o login já faz um sync) | Em *Dados no dispositivo*: 13 medicamentos · 3 atendimentos; as pessoas do seed aparecem no campo *Pessoa* |
| 7 | Cliente | Com **Simular conectividade** marcada, abrir **Registrar atendimento**, escolher *Juliana Alves*, preencher *Local*, *Queixa principal* (ex.: "Teste online"), alguns sinais vitais e clicar em **Salvar atendimento** | "Atendimento salvo no dispositivo."; na fila, **Pendentes: 0** (foi enviado na hora) |
| 8 | Portal | Em **Atendimentos**, clicar em **Atualizar** | O atendimento "Teste online" aparece no topo, com profissional RES0001 |
| 9 | Banco | Na VM, inserir um medicamento direto no banco (comando abaixo) | `INSERT 0 1` |
| 10 | Portal | Em **Atendimentos**, clicar em **Atualizar** (e em **Medicamentos**, para ver o novo) | Lista igual à do passo 8; em Medicamentos, 14 itens com o Cetoprofeno |
| 11 | Cliente | **Fila de sincronização** → **Sincronizar agora** | *Dados no dispositivo*: **14 medicamentos**; o Cetoprofeno aparece em *Medicamento administrado* |
| 12 | Cliente | **Desmarcar** *Simular conectividade* (fica **● Offline**). Em **Criar pessoa**: nome "Ana Offline", nascimento, sexo e um e-mail (ex.: `ana@example.com`) → **Salvar pessoa**. Em **Criar prontuário**: escolher "Ana Offline", tipo sanguíneo → **Salvar prontuário**. Em **Registrar atendimento**: escolher "Ana Offline", queixa "Teste offline" → **Salvar atendimento** | **Pendentes: 3**; na fila, Pessoa, Prontuário e Atendimento como *pendente*, nessa ordem |
| 13 | Portal | **Prontuários** e **Atendimentos** → **Atualizar** | "Ana Offline" **não** aparece |
| 14 | Cliente | **Marcar** *Simular conectividade* (volta para **● Online**) | O sync sai sozinho: **Pendentes: 0** e "Nada pendente: tudo foi enviado ao servidor." |
| 15 | Portal | **Prontuários** e **Atendimentos** → **Atualizar** | "Ana Offline" **aparece** nas duas listas |
| 16 | Portal | Em **Atendimentos**, no "Teste offline", clicar em **PDF** | O navegador baixa `ficha-<id>.pdf` com o atendimento, o paciente e o prontuário |
| 17 | Portal / Mailpit | No mesmo atendimento, clicar em **E-mail**, deixar o destinatário em branco (vai para o e-mail do paciente) e clicar em **Enviar**. Depois abrir `http://<ip-da-vm>:8025` | Portal: "Ficha enviada para ana@example.com."; no Mailpit, o e-mail "Ficha de atendimento" com o PDF em anexo |

Comando do passo 9 (na pasta do projeto, na VM):

```bash
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

```sql
INSERT INTO clinical.medication (name, active_ingredient, presentation, default_route)
VALUES ('Cetoprofeno', 'cetoprofeno', 'Ampola 100 mg/2 mL', 'intravenous');
```

Saia com `\q`. A coluna `default_route` aceita `intravenous`, `intramuscular`, `subcutaneous`, `oral`, `inhalation` e as demais da tabela (`db/init/02_tables.sql`).

**Extra (auditoria):** no portal, a tela **Auditoria** mostra as requisições de todos os serviços, inclusive as do client com `source = client` (enviadas por `POST /log` no sync).

## Problemas comuns

- **502 no portal ou na API depois de rebuildar um serviço:** `docker compose restart gateway` (o Nginx guarda o IP do contêiner antigo).
- **Client mostra tela ou comportamento antigo depois de um novo build:** o service worker ainda serve a versão anterior. Recarregue a página duas vezes ou, no DevTools, *Application → Storage → Clear site data* (isso também apaga o banco local e a fila; faça antes da demo, nunca com itens pendentes).
- **Client com dados de outra execução** (pessoas que não existem mais no servidor, depois de `docker compose down -v`): limpe os dados do site como acima e faça login de novo.
- **Login no client falha com erro de rede:** confira o `API_BASE_URL` do `preview` e se `http://<ip-da-vm>/health/auth` abre no notebook (firewall da VM, porta 80).
- **E-mail não chega no Mailpit:** `docker compose logs document mailpit`; o paciente precisa ter e-mail, ou informe um destinatário no diálogo de envio.
- **Atendimento falha na fila (Situação *falhou*):** o client já recusa, antes de gravar, os dados que o servidor negaria (o erro aparece no campo). Se ainda assim um item falhar, as regras do `clinical` e de `packages/shared/src/validation.ts` divergiram: a coluna *Erro* traz a mensagem do servidor. Corrija e registre de novo; o item falho não trava a fila.
- **Banco "sujo" para a demo:** `docker compose down -v && docker compose up -d --build` recria o banco só com o seed.
