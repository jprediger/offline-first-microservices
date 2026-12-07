# Padrões de projeto

Revisão da seção [Padrões de projeto](../README.md#padrões-de-projeto) do README antes da implementação.

**Restrições:**

- os padrões vêm do catálogo do [Refactoring.Guru](https://refactoring.guru/design-patterns/catalog) (os 22 padrões GoF);
- são **seis**, escolhidos por serem **fáceis de explicar** e por resolverem um problema real do projeto;
- código, rotas, campos e nomes de arquivo em inglês; comentários e documentação em português.

> Os esboços mostram só assinaturas e fluxo. Nomes de pacote e de arquivo são sugestões e devem seguir o scaffolding.
>
> As questões em aberto foram respondidas pelo usuário em 2026-12-07; as decisões estão no [§13](#13-decisões) e já foram incorporadas às seções abaixo.

## Sumário

- [1. Os seis padrões](#1-os-seis-padrões)
- [2. O que acontece com os padrões do README fora do catálogo](#2-o-que-acontece-com-os-padrões-do-readme-fora-do-catálogo)
- [3. Strategy: resolução de conflitos](#3-strategy-resolução-de-conflitos)
- [4. Chain of Responsibility: pipeline de middlewares](#4-chain-of-responsibility-pipeline-de-middlewares)
- [5. Observer: conectividade](#5-observer-conectividade)
- [6. Command: fila de operações offline](#6-command-fila-de-operações-offline)
- [7. Facade: API de dados do client](#7-facade-api-de-dados-do-client)
- [8. Adapter: cliente gRPC do document](#8-adapter-cliente-grpc-do-document)
- [9. Candidatos avaliados e descartados](#9-candidatos-avaliados-e-descartados)
- [10. Padrões de arquitetura (fora do catálogo)](#10-padrões-de-arquitetura-fora-do-catálogo)
- [11. Riscos do sync que não dependem de padrão](#11-riscos-do-sync-que-não-dependem-de-padrão)
- [12. Mudanças no README (aplicadas)](#12-mudanças-no-readme-aplicadas)
- [13. Decisões](#13-decisões)

---

## 1. Os seis padrões

| # | Padrão | Categoria | Onde | Linguagem | Em uma frase (para a apresentação) |
|---|---|---|---|---|---|
| 1 | **Strategy** | Comportamental | `services/clinical/.../sync/strategy/` | Java | "Quando o mesmo cadastro muda em dois lugares, a regra que decide quem vence é uma peça trocável por configuração." |
| 2 | **Chain of Responsibility** | Comportamental | `middleware/` (Go, Python), `filter/` (Java) | Go, Java, Python | "Toda requisição passa por uma fila de etapas (log → token → rota), e qualquer etapa pode barrar a requisição." |
| 3 | **Observer** | Comportamental | `apps/client/src/sync/connectivity.ts` | TypeScript | "Quando a conexão muda, quem se inscreveu é avisado: a tela troca o indicador e o sync começa sozinho." |
| 4 | **Command** | Comportamental | `apps/client/src/sync/commands/` (tabela `outbox`) | TypeScript | "Cada operação feita offline vira um objeto guardado numa fila, para ser executado quando a rede voltar." |
| 5 | **Facade** | Estrutural | `apps/client/src/data/clinical-facade.ts` | TypeScript | "A tela chama um método só, e a fachada esconde o banco local, a fila e o sync." |
| 6 | **Adapter** | Estrutural | `services/document/app/grpc_client/` | Python | "Um tradutor entre o formato do gRPC e o formato que o gerador de PDF entende." |

Os padrões 3, 4 e 5 contam uma história só no client:

```mermaid
flowchart LR
    UI["UI (React)"] -->|createEncounter()| FAC["Facade<br/>ClinicalFacade"]
    FAC -->|mesma transação| DEX[("Dexie<br/>encounters + outbox")]
    FAC -->|requestSync()| ENG["SyncEngine"]
    MON["ConnectivityMonitor<br/>(Observer)"] -->|avisa| ENG
    MON -->|avisa| UI
    ENG -->|lê a fila e executa| CMD["Command<br/>CreateEncounterCommand"]
    CMD -->|execute()| API["gateway → clinical / document"]
```

E cobrem as três linguagens do backend: Java (Strategy, Chain of Responsibility), Python (Adapter, Chain of Responsibility), Go (Chain of Responsibility) e TypeScript no client (Observer, Command, Facade).

---

## 2. O que acontece com os padrões do README fora do catálogo

**Repository**, **Outbox** e **API Gateway** não estão no catálogo: são padrões de arquitetura ou *enterprise* (Fowler, Richardson).

| No README | Situação | Padrão do catálogo que o expressa | Por quê |
|---|---|---|---|
| **Outbox** | Sai como nome de padrão; `outbox` continua sendo o nome da tabela | **Command** | Cada entrada da fila é uma operação transformada em objeto, que pode ser guardada, adiada e reexecutada: é a definição de Command. |
| **Repository** (client, local × remoto) | Sai | **Facade** | A tela fala com uma fachada só; o banco local, a fila e o sync ficam escondidos (§7). |
| **Repository** (servidores) | Não apresentar como padrão | — | É o Spring Data / pgx. Continua no código como camada de dados. |
| **API Gateway** | Sai da tabela de padrões; continua como **decisão de arquitetura** (decisão 5 do README) | — | Não é Facade: um Facade **simplifica** uma interface, e o Nginx repassa as **mesmas** rotas. No máximo seria um Proxy, e é configuração, não código. |
| **Chain of Responsibility / Middleware** | Fica, como **Chain of Responsibility** | Chain of Responsibility | O próprio Refactoring.Guru usa verificações de autenticação numa requisição como exemplo. |
| **Strategy**, **Observer** | Ficam | — | — |

---

## 3. Strategy: resolução de conflitos

**Onde:** `services/clinical/src/main/java/br/univates/medicalfield/clinical/sync/strategy/` (Java 21, Spring Boot). O `SyncService` em `.../sync/` usa a estratégia.

### 3.1 A ideia

Quando o mesmo registro foi alterado no servidor e no client, alguém tem que vencer. Em vez de um `if` no `SyncService`, cada regra é uma classe com a mesma interface, e a configuração escolhe qual usar.

**Onde pode haver conflito:** só em `patient` e `medical_record`. O atendimento e os seus filhos (avaliações com sinais vitais e Glasgow, medicações administradas) só recebem `INSERT` (decisão 2), então nunca entram em conflito.

Estratégias (decisão 3):

- **`last-write-wins`** (padrão): vence a alteração mais recente;
- **`server-wins`**: o que já está no servidor nunca é sobrescrito;
- **`merge-allergies`** (extra opcional): junta as alergias dos dois lados. O argumento clínico: com last-write-wins, se um socorrista registra uma alergia e outro altera o telefone do mesmo prontuário, a alteração mais recente pode apagar a alergia.

Com uma estratégia só, a interface não tem razão de existir; com duas, a troca por configuração **é** a demonstração do padrão.

Para saber **se há** conflito, o registro tem uma `version` controlada pelo servidor: o client envia a `baseVersion` que conhecia. Se o servidor ainda está nela, ninguém mexeu no registro e não há conflito. A Strategy só entra quando as versões divergem.

### 3.2 Esboço

```java
// sync/strategy/ConflictResolutionStrategy.java
public interface ConflictResolutionStrategy {
    String name();                                          // "last-write-wins", "server-wins", "merge-allergies"
    <T extends Syncable> Resolution<T> resolve(T current, T incoming);
}

public record Resolution<T>(T winner, Outcome outcome) {}
public enum Outcome { CLIENT_APPLIED, SERVER_KEPT, MERGED }

// implementado só por Patient e MedicalRecord (decisão 2)
public interface Syncable {
    UUID id();
    long version();               // incrementada pelo servidor a cada gravação
    Instant modifiedAt();         // corrigido pelo desvio de relógio do lote (decisão 4); é o que a estratégia compara
    Instant clientModifiedAt();   // horário original do dispositivo, guardado para auditoria
    String updatedBy();
}

@Component
class LastWriteWinsStrategy implements ConflictResolutionStrategy {
    public String name() { return "last-write-wins"; }
    public <T extends Syncable> Resolution<T> resolve(T current, T incoming) {
        int cmp = incoming.modifiedAt().compareTo(current.modifiedAt());
        if (cmp == 0) cmp = incoming.updatedBy().compareTo(current.updatedBy());   // desempate determinístico
        return cmp > 0 ? new Resolution<>(incoming, CLIENT_APPLIED) : new Resolution<>(current, SERVER_KEPT);
    }
}

@Component
class ServerWinsStrategy implements ConflictResolutionStrategy {
    public String name() { return "server-wins"; }
    public <T extends Syncable> Resolution<T> resolve(T current, T incoming) {
        return new Resolution<>(current, SERVER_KEPT);
    }
}

// extra opcional: last-write-wins nos demais campos + união das alergias (só para MedicalRecord)
@Component class MergeAllergiesStrategy implements ConflictResolutionStrategy { ... }   // Outcome.MERGED

// sync/SyncService.java — quem usa a estratégia
@Service
class SyncService {
    private final ConflictResolutionStrategy strategy;

    SyncService(List<ConflictResolutionStrategy> all,
                @Value("${medicalfield.sync.strategy:last-write-wins}") String chosen) {
        this.strategy = all.stream().filter(s -> s.name().equals(chosen)).findFirst()
            .orElseThrow(() -> new IllegalStateException("Unknown strategy: " + chosen));
    }

    // para cada item do push (patient e medical_record):
    //   current == null                         → insere
    //   item.baseVersion() == current.version() → aplica (sem conflito)
    //   senão                                   → strategy.resolve(current, incoming)
    //                                             + INSERT em clinical.sync_conflict
    //                                               (entity, entity_id, strategy, outcome, base_version, server_version)
}
```

### 3.3 Riscos

- **Relógio do dispositivo (decisão 4).** Last-write-wins com o carimbo do client quebraria com o relógio errado: um tablet com a data em 2030 venceria todos os conflitos. O client envia no lote o `sentAt` (o relógio dele na hora do envio); o servidor calcula `offset = now − sentAt`, soma esse offset ao `modifiedAt` de cada item e guarda os dois horários: o original (`client_modified_at`) e o corrigido (`modified_at`). Carimbos ainda no futuro depois da correção são limitados a `now`. A correção supõe que o desvio do relógio ficou constante durante o período offline.
- **Hora clínica × hora da edição.** A comparação usa `modifiedAt` (última alteração), não `startedAt` (hora do atendimento).
- **Atendimento imutável (decisão 2).** O atendimento, as avaliações (sinais vitais, Glasgow) e as medicações administradas só recebem `INSERT`. Uma correção é um registro novo com `corrects_id` apontando para o anterior, que continua no banco, como exige a Resolução CFM 1.638/2002 para o prontuário. Cada registro tem UUID próprio: dois socorristas registrando ao mesmo tempo geram dois registros, não um conflito. O servidor deve recusar (`REJECTED`) qualquer `update` nessas entidades.
- **Last-write-wins pode apagar uma alergia.** É o motivo da estratégia opcional `merge-allergies`. Se ela não for implementada, o risco fica documentado.
- **Conflito invisível.** Todo conflito gera uma linha em `clinical.sync_conflict` e o desfecho volta na resposta do push; sem isso, não dá para provar que a estratégia agiu.

### 3.4 Como demonstrar

O roteiro de 17 passos **não muda** (decisão 5) e não tem nenhum conflito: o passo 12 só cria registros novos. A Strategy é demonstrada fora do roteiro, em três partes:

1. **Testes automatizados** (JUnit): um teste por estratégia (`last-write-wins` com o client mais recente, com o servidor mais recente, empate e relógio adiantado; `server-wins` sempre mantendo o servidor) e um teste do `SyncService` que monta um conflito por `baseVersion` desatualizada e verifica a linha em `clinical.sync_conflict`. Rodar ao vivo: `mvn test -Dtest='*Strategy*Test,SyncServiceTest'`.
2. **A tabela `clinical.sync_conflict`** consultada no banco, com entidade, estratégia, resultado e versões de cada conflito:

   ```sql
   SELECT entity, entity_id, strategy, outcome, base_version, server_version, created_at
   FROM clinical.sync_conflict ORDER BY created_at DESC;
   ```

3. **A troca por variável de ambiente**: `SYNC_STRATEGY=server-wins` no `.env`, `docker compose up -d clinical`, rodar o mesmo conflito (pelo teste de integração ou por dois `POST /sync/push` no Postman com a mesma `baseVersion`) e mostrar na tabela a coluna `strategy` e o `outcome` mudando.

---

## 4. Chain of Responsibility: pipeline de middlewares

**Onde:**

| Serviço | Linguagem | Local | Mecanismo |
|---|---|---|---|
| auth | Go | `services/auth/internal/middleware/` | `func(http.Handler) http.Handler` |
| clinical | Java | `.../clinical/filter/` (HTTP) e `.../clinical/grpc/` (gRPC) | `OncePerRequestFilter` + `FilterChain`; `ServerInterceptor` |
| document | Python | `services/document/app/middleware/` | middleware Starlette; JWT como dependência do FastAPI |

### 4.1 A ideia

Cada etapa recebe a requisição e decide: faz a sua parte e **passa adiante**, ou **barra** (o JWT responde 401 e a rota nunca roda). A ordem é a mesma nos três serviços:

```
RequestId → AccessLog → JWT → rota
```

O AccessLog fica **antes** do JWT para que os 401 também sejam registrados (exigência da auditoria no README). O JWT grava o profissional num contexto que o AccessLog lê quando a requisição volta.

> Em Go, a técnica usada para montar a cadeia (`func(http.Handler) http.Handler`) tem a forma de um Decorator. A **intenção** é de Chain of Responsibility, porque o JWT pode barrar a requisição. Vale a frase na apresentação; não vale contar como um sétimo padrão.

### 4.2 Esboço

```go
// Go — cada middleware é um elo da cadeia
func JWT(secret []byte) func(http.Handler) http.Handler {
    return func(next http.Handler) http.Handler {
        return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
            claims, err := validate(r, secret)
            if err != nil { http.Error(w, "unauthorized", http.StatusUnauthorized); return }  // barra
            authInfo(r.Context()).ProfessionalID = claims.Subject
            next.ServeHTTP(w, r)                                                              // passa adiante
        })
    }
}

r.Use(RequestID, AccessLog(sink))
r.Post("/auth/login", h.Login)                                          // fora do JWT
r.Group(func(r chi.Router) { r.Use(JWT(secret)); r.Get("/profissional", h.List) })
```

```java
// Java — a FilterChain do Servlet é a cadeia; @Order define a posição de cada elo
@Component @Order(Ordered.HIGHEST_PRECEDENCE)      class RequestIdFilter extends OncePerRequestFilter { ... }
@Component @Order(Ordered.HIGHEST_PRECEDENCE + 10) class AccessLogFilter extends OncePerRequestFilter {
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        long start = System.nanoTime();
        try { chain.doFilter(req, res); }                                    // passa adiante
        finally { sink.write(AccessLogEntry.of(req, res.getStatus(), start, AuthContext.professionalId(req))); }
    }
}
@Component @Order(Ordered.HIGHEST_PRECEDENCE + 20) class JwtFilter extends OncePerRequestFilter {
    protected void doFilterInternal(...) {
        if (!isValid(req)) { res.sendError(401); return; }                  // barra
        chain.doFilter(req, res);
    }
}
// gRPC: a mesma ideia com AccessLogInterceptor e JwtInterceptor (lêem "authorization" e "x-request-id" dos metadata)
```

```python
# Python — no Starlette o ÚLTIMO middleware adicionado é o MAIS EXTERNO
app.add_middleware(AccessLogMiddleware, sink=sink)
app.add_middleware(RequestIdMiddleware)

# JWT como dependência por rota: /health fica de fora sem lista de exceções
async def current_professional(request: Request, cred=Depends(bearer)) -> Professional:
    ...  # 401 barra; senão grava request.state.professional_id para o AccessLog
```

O registro gravado segue o contrato de log: `timestamp, service, source, ip, professional_id, method, route, status, duration_ms, request_id`.

### 4.3 Riscos

- **Ordem errada é silenciosa.** Com o JWT antes do AccessLog, os 401 somem da auditoria sem erro nenhum. No FastAPI a ordem de registro é o inverso do que parece.
- **Sem Spring Security (decisão 6).** O `clinical` usa só filtros próprios (`OncePerRequestFilter`), com a ordem explícita por `@Order` e igual à dos outros serviços. Ninguém deve acrescentar a dependência `spring-boot-starter-security` depois: ela traz uma cadeia própria, que passaria a rodar antes do AccessLog.
- **Log que derruba a requisição.** Se o `INSERT` em `audit.access_log` falhar, a resposta não pode falhar junto: gravação *best-effort*, sempre com a cópia no stdout.
- **IP do cliente.** Atrás do gateway todos veem o IP do Nginx: o AccessLog lê `X-Real-IP` / `X-Forwarded-For`.
- **LGPD.** Nada de corpo de requisição nem dado de paciente no log.

### 4.4 Como demonstrar

- `curl` sem token em cada serviço → 401 **e** a linha em `audit.access_log` com `professional_id = null`: prova de que a cadeia está na ordem certa.
- Passo 16 (PDF): linhas do `document` (HTTP) e do `clinical` (gRPC) com o **mesmo** `request_id`.
- `docker compose logs -f auth clinical document`: o mesmo JSON vindo de três linguagens.

---

## 5. Observer: conectividade

**Onde:** `apps/client/src/sync/connectivity.ts` (TypeScript).

### 5.1 A ideia

O `ConnectivityMonitor` guarda o estado da conexão e avisa os inscritos **só quando ele muda**. Inscritos: o indicador na tela e o `SyncEngine`, que começa a sincronizar ao ficar online.

O estado combina a chave de simulação **e** a rede real: `online = simulatedOnline && navigator.onLine`.

### 5.2 Esboço

```ts
export type Connectivity = 'online' | 'offline';
type Listener = (state: Connectivity) => void;

export class ConnectivityMonitor {
  private listeners = new Set<Listener>();
  private simulatedOnline = loadToggle();          // persistida: recarregar a página mantém o modo
  private state: Connectivity = this.compute();

  constructor() {
    window.addEventListener('online', () => this.update());
    window.addEventListener('offline', () => this.update());
  }

  subscribe = (fn: Listener): (() => void) => { this.listeners.add(fn); return () => this.listeners.delete(fn); };
  getState = (): Connectivity => this.state;
  setSimulatedOnline(online: boolean): void { this.simulatedOnline = online; saveToggle(online); this.update(); }

  private compute(): Connectivity { return this.simulatedOnline && navigator.onLine ? 'online' : 'offline'; }
  private update(): void {
    const next = this.compute();
    if (next === this.state) return;               // avisa só quando muda
    this.state = next;
    this.listeners.forEach(l => l(next));
  }
}

// Na tela (React): const state = useSyncExternalStore(monitor.subscribe, monitor.getState);
// No sync:         monitor.subscribe(s => { if (s === 'online') syncEngine.requestSync(); });
```

### 5.3 Riscos

- **Rede oscilando.** `offline → online → offline → online` em segundos gera vários avisos. Se cada um iniciasse um sync, a mesma operação seria enviada duas vezes. Solução simples no `SyncEngine`: uma flag "já estou sincronizando" (§6.2). A idempotência do servidor é a última defesa.
- **A chave tem que valer para tudo.** Em modo offline simulado nenhuma requisição sai, nem uma já em andamento (abortar com `AbortController`). Senão o passo 13 pode "vazar" dados para o portal.
- **`navigator.onLine` mente**: diz `true` com Wi-Fi sem internet. Uma falha de envio não muda o estado; o sync tenta de novo mais tarde.

### 5.4 Como demonstrar

- Passos 12 → 14: com a chave em offline, o indicador fica vermelho e o contador de pendências sobe; ao virar online, o contador zera **sem clique**.
- Extra: desligar o Wi-Fi do notebook e mostrar que o indicador também muda.

---

## 6. Command: fila de operações offline

**Onde:** `apps/client/src/sync/commands/` e `apps/client/src/sync/sync-engine.ts` (TypeScript). A fila é a tabela `outbox` do Dexie (`apps/client/src/db/database.ts`).

### 6.1 A ideia

Cada operação feita offline (criar ou alterar paciente, criar ou alterar prontuário, registrar atendimento, enviar logs) vira um **objeto** com tudo o que é preciso para executá-la depois. Os objetos ficam guardados na fila e o `SyncEngine` executa um por um quando a rede volta.

| Papel no Command | No MedicalField |
|---|---|
| Comando | interface `SyncCommand` |
| Comandos concretos | `CreatePatientCommand`, `UpdatePatientCommand`, `CreateMedicalRecordCommand`, `UpdateMedicalRecordCommand`, `CreateEncounterCommand`, `SendLogsCommand` |
| Quem executa de fato (*receiver*) | `ClinicalApi` (`POST /sync/push`) e `DocumentApi` (`POST /log`) |
| Quem dispara (*invoker*) | `SyncEngine.runQueue()` |
| Quem cria o comando | `ClinicalFacade` (§7) |

O comando é gravado na **mesma transação do Dexie** que a entidade: não existe atendimento salvo sem comando na fila, nem comando sem atendimento.

Não existe `UpdateEncounterCommand`: o atendimento e os seus filhos só recebem `INSERT`, e uma correção é um `CreateEncounterCommand` (ou de um filho) com `corrects_id` no payload (decisão 2).

### 6.2 Esboço

```ts
// db/database.ts — formato decidido (decisão 7)
export interface OutboxEntry {
  seq?: number;                                // chave auto-incremento: ordem garantida de criação
  commandId: string;                           // UUID do comando: chave de idempotência no servidor
  operation: 'create' | 'update';              // 'update' só para patient e medical-record
  entity: string;                              // 'patient', 'medical-record', 'encounter', ... (nomes do E1)
  entityId: string;                            // UUID do registro afetado
  payload: unknown;                            // snapshot completo do registro
  baseVersion?: number;                        // versão do servidor que o client conhecia (só em 'update')
  createdAt: string;                           // ISO-8601, relógio do dispositivo
  status: 'pending' | 'sending' | 'failed';    // 'failed' aparece na tela e não trava a fila
  attempts: number;
  lastError?: string;
}

db.version(1).stores({ outbox: '++seq, status, entity' });

// sync/commands/sync-command.ts
export interface SyncCommand {
  execute(receivers: Receivers): Promise<CommandResult>;
}
export type CommandResult = 'done' | 'retry-later' | 'rejected';

export class CreateEncounterCommand implements SyncCommand {
  constructor(private entry: OutboxEntry) {}
  async execute({ clinical }: Receivers): Promise<CommandResult> {
    const [result] = await clinical.push({ sentAt: new Date().toISOString(), items: [toPushItem(this.entry)] });
    return toCommandResult(result);      // APPLIED/DUPLICATE/CONFLICT_RESOLVED → done; MISSING_DEPENDENCY → retry-later
  }
}

// sync/commands/registry.ts — a fila guarda dados; aqui eles voltam a ser comandos
const builders: Record<string, (e: OutboxEntry) => SyncCommand> = {
  'create:patient':        e => new CreatePatientCommand(e),
  'update:patient':        e => new UpdatePatientCommand(e),
  'create:medical-record': e => new CreateMedicalRecordCommand(e),
  'update:medical-record': e => new UpdateMedicalRecordCommand(e),
  'create:encounter':      e => new CreateEncounterCommand(e),       // filhos do atendimento seguem o mesmo formato
  'create:access-log':     e => new SendLogsCommand(e),
};
export const toCommand = (e: OutboxEntry) => builders[`${e.operation}:${e.entity}`](e);

// sync/sync-engine.ts — o invoker
export class SyncEngine {
  private running = false;

  async requestSync(): Promise<void> {
    if (this.running || this.monitor.getState() === 'offline') return;   // nunca dois syncs ao mesmo tempo
    this.running = true;
    try {
      for (const entry of await db.outbox.where('status').equals('pending').sortBy('seq')) {
        await db.outbox.update(entry.seq!, { status: 'sending' });
        try {
          const result = await toCommand(entry).execute(this.receivers);
          if (result === 'done') await db.outbox.delete(entry.seq!);
          else if (result === 'rejected') await db.outbox.update(entry.seq!, { status: 'failed' });
          else await db.outbox.update(entry.seq!, { status: 'pending', attempts: entry.attempts + 1 });
        } catch (err) {                      // rede caiu, 5xx ou 401: volta para a fila sem perder nada
          await db.outbox.update(entry.seq!, { status: 'pending', attempts: entry.attempts + 1, lastError: String(err) });
          if (isUnauthorized(err)) this.auth.requestLogin();   // token vencido (decisão 8)
          break;                             // para o ciclo; a ordem da fila é preservada
        }
      }
    } finally { this.running = false; }
  }
}
```

No servidor, o push é idempotente pela tabela `clinical.processed_command (command_id PK)`: o `INSERT` do `commandId` acontece na mesma transação que aplica o item. Se o `commandId` já estiver lá, nada é reaplicado e a resposta é `DUPLICATE`.

### 6.3 Riscos

- **Objetos com métodos não vão para o IndexedDB.** A fila guarda só **dados** (`OutboxEntry`) e o `registry.ts` reconstrói o comando na hora de executar. É o erro mais comum ao guardar Commands.
- **Ordem paciente → prontuário → atendimento.** O atendimento não pode chegar ao servidor antes do paciente (chave estrangeira). A fila é processada em ordem de `seq` (auto-incremento), que já põe o pai antes do filho; `createdAt` não serviria, porque dois registros no mesmo milissegundo ou um ajuste no relógio trocariam a ordem. Uma falha interrompe o ciclo (`break`), para um filho não passar na frente do pai que ficou para trás. O servidor também reordena por tipo dentro de cada push, e devolve `MISSING_DEPENDENCY` se mesmo assim faltar o pai.
- **Reenvio.** Se a resposta se perder depois de o servidor gravar, o comando é enviado de novo com o mesmo `commandId`, e a tabela `clinical.processed_command` impede a reaplicação (Idempotent Receiver, §10).
- **Entrada presa em `sending`.** Se a aba fechar no meio do envio, a entrada fica em `sending` para sempre. Ao iniciar o app, voltar todas as entradas `sending` para `pending`; o reenvio é seguro pelo `commandId`.
- **Fila travada por um item ruim.** Um comando rejeitado por validação (422) vai para `status: 'failed'` e aparece na tela; não bloqueia os seguintes.
- **Sem desfazer.** O Command do catálogo costuma vir com *undo*; aqui não faz sentido (registro clínico não se desfaz). Dizer isso na apresentação.

### 6.4 Como demonstrar

- Passo 12: DevTools → Application → IndexedDB → `outbox` com três entradas, na ordem paciente → prontuário → atendimento.
- Passo 14: aba Network com os `POST /sync/push` (e o `POST /log`) saindo em ordem, e a fila esvaziando.
- **Reenvio ao vivo:** copiar um push como cURL no DevTools e reenviar pelo terminal: o portal continua com um registro só.

---

## 7. Facade: API de dados do client

**Onde:** `apps/client/src/data/clinical-facade.ts` (TypeScript).

### 7.1 A ideia

Registrar um atendimento envolve várias peças: gerar o UUID, gravar no Dexie, criar o comando na fila na mesma transação e pedir um sync. A tela não precisa saber de nada disso: chama `facade.createEncounter(data)`.

Isso substitui o "Repository que escolhe entre o banco local e a API" do README. A fachada **sempre** grava local e enfileira (decisão 1); quem decide se há rede é o `SyncEngine`. Online, o sync sai na hora (o passo 7 do roteiro continua funcionando); offline, o comando espera na fila. Assim existe um caminho de escrita só, em vez de um para online e outro para offline.

### 7.2 Esboço

```ts
export class ClinicalFacade {
  constructor(private sync: SyncEngine) {}

  async createEncounter(data: NewEncounter): Promise<Encounter> {
    const encounter: Encounter = { ...data, id: crypto.randomUUID(), modifiedAt: new Date().toISOString() };
    await db.transaction('rw', db.encounters, db.outbox, async () => {
      await db.encounters.add(encounter);
      await db.outbox.add({ commandId: crypto.randomUUID(), operation: 'create', entity: 'encounter',
                            entityId: encounter.id, payload: encounter, createdAt: encounter.modifiedAt,
                            status: 'pending', attempts: 0 });
    });
    this.sync.requestSync();             // se estiver offline, não faz nada
    return encounter;
  }

  // correção de atendimento = registro novo apontando para o anterior (decisão 2)
  correctEncounter(previousId: string, data: NewEncounter): Promise<Encounter>;   // grava com corrects_id = previousId

  createPatient(data: NewPatient): Promise<Patient>;
  updatePatient(id: string, changes: PatientChanges): Promise<Patient>;            // leva a baseVersion local
  createMedicalRecord(data: NewMedicalRecord): Promise<MedicalRecord>;
  updateMedicalRecord(id: string, changes: MedicalRecordChanges): Promise<MedicalRecord>;
  listEncounters(patientId: string): Promise<Encounter[]>;
  listMedications(): Promise<Medication[]>;
  pendingCount(): Promise<number>;
}
```

### 7.3 Riscos

- **Fachada furada.** Componentes React importando `db` direto quebram o padrão. Regra: a tela só conhece a fachada.
- **Fachada gigante.** Se crescer demais, dividir por assunto (`PatientsFacade`, `EncountersFacade`).
- **Pull sobrescrevendo pendências.** Se o pull trouxer a versão do servidor de um registro com alteração local ainda na fila, a alteração se perde. Regra: enviar antes de receber, e o pull não sobrescreve registros com comando pendente.

### 7.4 Como demonstrar

- No código: as telas importam só `ClinicalFacade`; mostrar o `createEncounter` com a transação que grava o atendimento e o comando juntos.
- Na tela: registrar um atendimento offline e ver a confirmação instantânea, sem esperar rede.

---

## 8. Adapter: cliente gRPC do document

**Onde:** `services/document/app/grpc_client/` (Python).

### 8.1 A ideia

O gerador de PDF precisa dos dados do atendimento. O que existe é o código gerado pelo `protoc` a partir de `proto/clinical.proto`, com mensagens protobuf, metadata e erros `grpc.RpcError`. O Adapter traduz essa interface para a que o `document` espera, e o resto do serviço não sabe que existe gRPC.

### 8.2 Esboço

```python
# app/grpc_client/port.py — a interface que o document espera
class EncounterProvider(Protocol):
    def get_details(self, encounter_id: UUID, ctx: RequestContext) -> EncounterDetails: ...

# app/grpc_client/adapter.py — o Adapter
class GrpcClinicalAdapter(EncounterProvider):
    def __init__(self, stub: clinical_pb2_grpc.ClinicalServiceStub, timeout_s: float = 3.0):
        self._stub, self._timeout = stub, timeout_s

    def get_details(self, encounter_id: UUID, ctx: RequestContext) -> EncounterDetails:
        try:
            resp = self._stub.GetEncounterDetails(
                clinical_pb2.EncounterRequest(encounter_id=str(encounter_id)),
                metadata=[("authorization", f"Bearer {ctx.token}"), ("x-request-id", ctx.request_id)],
                timeout=self._timeout)
        except grpc.RpcError as e:
            raise translate_error(e)     # NOT_FOUND → EncounterNotFound (404); UNAVAILABLE → ClinicalUnavailable (503)
        return EncounterDetails(          # protobuf → dataclass do document
            encounter_id=UUID(resp.encounter_id),
            patient=Patient(id=UUID(resp.patient.id), name=resp.patient.name),
            started_at=datetime.fromisoformat(resp.started_at),
            professional_id=resp.professional_id)

# app/report/service.py — usa só a interface
class ReportService:
    def __init__(self, encounters: EncounterProvider, ...): ...
```

### 8.3 Riscos

- **Tipos protobuf vazando.** Se `clinical_pb2.EncounterDetails` aparecer no gerador de PDF, o Adapter não está fazendo o papel dele. A dataclass do `document` tem o mesmo nome por clareza, mas é outro tipo.
- **Erros gRPC sem tradução** viram 500 genérico. O Adapter converte para exceções do `document`, e a rota responde 404 ou 503.
- **Contexto.** O token e o `X-Request-ID` vão nos metadata; sem isso, a correlação dos logs quebra.

### 8.4 Como demonstrar

- Teste unitário do `ReportService` com um `EncounterProvider` falso, sem gRPC e sem `clinical` rodando: é a prova do valor do Adapter.
- Passo 16: `GET /ficha/{id}/pdf` gera a ficha, com o mesmo `request_id` nos logs dos dois serviços.
- Extra: `docker compose stop clinical` e pedir o PDF → 503 com mensagem clara, não 500.

---

## 9. Candidatos avaliados e descartados

| Padrão | Onde poderia estar | Por que não entra |
|---|---|---|
| **State** | Motor de sync (offline / online / sincronizando / aguardando) | Funciona, mas são quatro estados e oito transições para explicar. A flag `running` do `SyncEngine` (§6.2) resolve o mesmo problema (dois syncs ao mesmo tempo) numa linha. |
| **Builder** | Montagem da ficha (PDF + resumo do e-mail) | Só se justifica com duas representações da ficha; o e-mail leva o PDF anexo, e um template resolve. |
| **Decorator** | Middlewares Go | É a técnica usada para montar a Chain of Responsibility em Go (§4.1), não um padrão a mais. |
| **Proxy** | Client chamando a API direto quando online; Nginx | Só faria sentido se a escrita online fosse direto para a API, o que cria dois caminhos de escrita (§7.1). O Nginx é configuração. |
| **Factory Method** | Escolher a estratégia de conflito; reconstruir comandos da fila | O que existe nos dois casos é um mapa/função que devolve a instância certa (ou a injeção do Spring). O Factory Method do catálogo exige um método de criação sobrescrito por subclasses. Chamar de Factory Method seria um erro de nome fácil de apontar na banca. |
| **Singleton** | Instância do Dexie (`export const db`); beans do Spring | Existe uma instância só, mas por módulo ou por injeção, não pelo Singleton do GoF (classe que controla a própria instância com construtor privado). |
| **Template Method** | Ficha; `OncePerRequestFilter` do Spring | No Spring é do framework (`doFilter` chama o gancho `doFilterInternal`); vale uma frase, não um item da lista. |
| Composite, Memento, Mediator, Iterator, Abstract Factory, Bridge, Flyweight, Prototype, Visitor | — | Sem problema real no projeto que eles resolvam. |

---

## 10. Padrões de arquitetura (fora do catálogo)

Não entram na lista de padrões de projeto, mas são decisões do projeto e merecem nome na seção **Decisões de arquitetura** do README:

| Padrão | Onde | No README |
|---|---|---|
| **API Gateway** | `gateway/nginx.conf` | Decisão 5. Sai da tabela de padrões. |
| **Database per Service** (um schema por serviço) | `db/init/01_schemas.sql` | Decisão 9, sem o nome. Exceção: `audit` é compartilhado, só inserção. |
| **Idempotent Receiver** | `POST /sync/push` (tabela `clinical.processed_command`), `POST /log` | Decisão 11, sem o nome. É o que torna seguro o reenvio dos comandos. |
| **Correlation Identifier** | `X-Request-ID` no gateway, middlewares e metadata gRPC | Citado como "correlação". |
| **Access Token** | JWT validado em cada serviço | Decisão 7, sem o nome. |
| **Repository** | Camada de dados dos serviços | Detalhe de implementação. |

---

## 11. Riscos do sync que não dependem de padrão

- **Push com resposta por item.** Uma transação para o lote inteiro faz um item inválido travar os outros. Processar item a item e devolver o desfecho de cada um: `APPLIED`, `DUPLICATE`, `CONFLICT_RESOLVED`, `MISSING_DEPENDENCY`, `REJECTED`. Contrato sugerido: `PushRequest { sentAt, items[] }`, `PushItem { commandId, operation, entity, entityId, baseVersion, payload }`, `PushResult { commandId, status, serverVersion, message }`.
- **Token vencido: risco aceito (decisão 8).** O JWT vale 12 h (um turno) e não há refresh token. Offline, o client **não** valida o token: o socorrista continua registrando mesmo com o token vencido. Se o token estiver vencido na hora do sync, o servidor responde 401, o client pede login de novo e a fila fica intacta. Consequências aceitas: um dispositivo perdido continua abrindo o app offline com a sessão salva, e um turno maior que 12 h exige novo login antes de sincronizar.
- **Cursor do pull.** `GET /sync/pull?since=` usa um valor que o **servidor** devolveu no pull anterior, nunca o relógio do client. Como o passo 9 insere medicamentos pelo `psql`, `updated_at` precisa de `DEFAULT now()`, senão o pull não enxerga o insert manual.
- **Gateway:** gerar o `X-Request-ID` quando não vier e repassar `X-Real-IP` / `X-Forwarded-For`.
- **Conteúdo da ficha.** O `EncounterDetails` do proto tem hoje só paciente, início e profissional. A ficha (passo 16) precisa de sinais vitais, Glasgow, triagem e medicações: o proto cresce no E6, e o Adapter cresce junto.

---

## 12. Mudanças no README (aplicadas)

**Aplicadas** no README pela sessão principal em 2026-12-07 (decisão 9), exceto qualquer mudança no roteiro de testes, que não muda (decisão 5). Ficam aqui como registro do que mudou e por quê.

**Seção "Padrões de projeto": a tabela passou a ser:**

| Padrão | Onde | O que resolve |
|---|---|---|
| **Strategy** | `services/clinical/.../sync/strategy` | Regra de resolução de conflitos trocável por configuração (`last-write-wins`, `server-wins`) |
| **Chain of Responsibility** | `middleware/` (Go, Python), `filter/` (Java) | Etapas access log → JWT → rota em cada serviço; qualquer etapa pode barrar |
| **Observer** | `apps/client/src/sync/connectivity.ts` | A mudança de conexão avisa a tela e dispara o sync |
| **Command** | `apps/client/src/sync/commands` | Cada operação offline vira um objeto na fila (tabela `outbox`), executado no sync |
| **Facade** | `apps/client/src/data` | A tela chama um método só; banco local, fila e sync ficam escondidos |
| **Adapter** | `services/document/app/grpc_client` | Traduz o gRPC para o formato que o gerador de PDF usa |

**Outros trechos:**

| Onde no README | Texto novo |
|---|---|
| Estrutura do repositório, `apps/client/src/db/` | Comentário: "schema do Dexie (IndexedDB)". Acrescentar `data/  # Facade de dados para a tela`. |
| Estrutura do repositório, `apps/client/src/sync/` | Comentário: "Observer (conectividade) e Command (fila de sincronização)". |
| Estrutura do repositório, `services/document/app/pdf/` | Renomear para `report/` (geração da ficha), seguindo a convenção em inglês. |
| `client`: "Fila de sincronização (Outbox)…" | "Fila de comandos de sincronização (tabela `outbox`) executada automaticamente quando a conexão volta." |
| Nota da chave de simulação ("em modo offline, o Repository não chama a API…") | "O client sempre grava no banco local e enfileira um comando. A chave controla o sync: em modo offline nenhuma requisição sai; ao voltar online, os comandos da fila são executados." |
| Sincronização offline, item 2 (Outbox) | "**Command:** toda gravação local gera, na mesma transação, um comando na fila `outbox` (`commandId`, `operation`, `entity`, `entityId`, `payload`, `createdAt`)." |
| Sincronização offline, item 3 (Observer) | "…na transição offline → online, o sync executa a fila; um novo aviso durante o envio não inicia outro sync." |
| Sincronização offline, item 4 (Strategy) | "…a estratégia padrão é last-write-wins sobre o horário de modificação, corrigido pelo desvio de relógio do dispositivo. Atendimentos são imutáveis depois de criados." |
| Decisões de arquitetura 9 e 11 | Acrescentar os nomes "Database per Service" e "Idempotent Receiver". |

---

## 13. Decisões

Respostas do usuário às questões em aberto, em 2026-12-07.

| # | Pergunta | Decisão |
|---|---|---|
| 1 | Caminho de escrita do client: sempre local + fila, ou caminho duplo? | Sempre grava local e enfileira; se estiver online, o sync sai na hora. A Facade fica (§7). |
| 2 | O atendimento pode ser editado? | Não: atendimento, avaliações (sinais vitais, Glasgow) e medicações administradas só recebem `INSERT`; correção é um registro novo com `corrects_id` (Resolução CFM 1.638/2002). Conflito só em `patient` e `medical_record` (§3). |
| 3 | Quais estratégias de conflito? | `last-write-wins` (padrão) e `server-wins`; `merge-allergies` como extra opcional, porque o last-write-wins pode apagar uma alergia (§3.1). |
| 4 | Como tratar o relógio do dispositivo? | O servidor corrige o `modifiedAt` pelo desvio calculado com o `sentAt` do lote e guarda o horário original e o corrigido (§3.3). |
| 5 | Acrescentar um passo de conflito ao roteiro? | Não: o roteiro não muda. A Strategy é demonstrada por testes automatizados, pela tabela `clinical.sync_conflict` e pela troca por variável de ambiente, fora do roteiro (§3.4). |
| 6 | Spring Security no `clinical`? | Não: só filtros próprios (`OncePerRequestFilter`) (§4.3). |
| 7 | Formato do `OutboxEntry`? | `seq` (`'++seq, status, entity'`), `commandId`, `operation`, `entity`, `entityId`, `payload`, `baseVersion?`, `createdAt`, `status` (`pending`/`sending`/`failed`), `attempts`, `lastError?`; no servidor, `clinical.processed_command (command_id PK)` (§6.2). |
| 8 | Validade do JWT offline? | 12 h, sem refresh token; offline o client não valida o token; token vencido no sync pede novo login sem mexer na fila. Risco aceito (§11). |
| 9 | Aplicar o §12 no README? | Sim, aplicado pela sessão principal, exceto mudanças no roteiro (§12). |
