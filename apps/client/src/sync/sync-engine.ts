import {
  HttpError,
  listEncounters,
  listMedicalRecords,
  listMedications,
  onRequest,
  sendLogs,
} from '@medicalfield/shared';
import { db, type OutboxEntry } from '../db/database.ts';
import { commandFor } from './commands.ts';
import type { ConnectivityMonitor } from './connectivity.ts';

// Invoker dos Commands. Um ciclo de sync:
//   1. envia a outbox em ordem de seq (2xx/409 = feito; outro 4xx = falho, segue;
//      rede/5xx = para e tenta depois; 401 = para e pede login, fila intacta);
//      prontuário e atendimento só saem depois que a pessoa deles saiu da fila;
//   2. baixa os dados de apoio (GET /medicamento, /prontuario, /atendimento);
//   3. envia os logs locais (POST /log).
// Só um ciclo por vez, também entre abas (Web Locks): a outbox do IndexedDB é uma só.
// Um pedido durante o ciclo agenda mais uma volta no fim.
// Volta da conexão: a transição para online dispara o sync; e um ciclo que parou por
// rede/5xx tenta de novo a cada `retryDelayMs` (navigator.onLine pode dizer "online"
// com a rede fora, e aí não há transição para avisar).

export interface SyncStatus {
  running: boolean;
  needsLogin: boolean;
  lastError?: string;
  lastSyncAt?: string;
}

type Outcome = 'ok' | 'stop' | 'login';

const LOG_BATCH = 1000; // máximo do POST /log
const LOCK = 'medicalfield-sync';
export const WAITING_PARENT = 'aguardando a pessoa ser sincronizada';

export class SyncEngine {
  status: SyncStatus = { running: false, needsLogin: false };
  private listeners = new Set<(s: SyncStatus) => void>();
  private current: Promise<void> | null = null;
  private again = false;
  private abort = new AbortController();
  private unsubscribe: (() => void) | null = null;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;

  constructor(
    private readonly monitor: ConnectivityMonitor,
    private readonly getToken: () => string | null,
    private readonly onUnauthorized: () => void,
    private readonly retryDelayMs = 10_000,
  ) {}

  /** Recupera entradas presas, passa a observar a conectividade e tenta um sync. */
  async start(): Promise<void> {
    await withSyncLock(recoverStuck);
    this.unsubscribe = this.monitor.subscribe((state) => {
      if (state === 'online') void this.requestSync();
      else {
        this.clearRetry();
        this.abort.abort(); // modo offline: nenhuma requisição continua saindo
      }
    });
    await this.requestSync();
  }

  stop(): void {
    this.unsubscribe?.();
    this.unsubscribe = null;
    this.clearRetry();
    this.abort.abort();
  }

  subscribe(listener: (s: SyncStatus) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /** Novo login: libera o sync que tinha parado no 401. */
  loggedIn(): void {
    this.setStatus({ needsLogin: false, lastError: undefined });
    void this.requestSync();
  }

  requestSync(): Promise<void> {
    if (this.current) {
      this.again = true;
      return this.current;
    }
    this.current = (async () => {
      try {
        do {
          this.again = false;
          await this.runOnce();
        } while (this.again);
      } finally {
        this.current = null;
      }
    })();
    return this.current;
  }

  private async runOnce(): Promise<void> {
    const token = this.getToken();
    if (this.monitor.state !== 'online' || !token || this.status.needsLogin) return;
    this.clearRetry();
    this.abort = new AbortController();
    const signal = this.abort.signal;
    this.setStatus({ running: true });
    let outcome: Outcome = 'stop';
    try {
      outcome = await withSyncLock(async () => {
        await recoverStuck(); // com a trava na mão nenhuma aba está enviando: "sending" é resto de aba fechada
        const pushed = await this.push(token, signal);
        return pushed === 'ok' ? this.download(token, signal) : pushed;
      });
      if (outcome === 'ok') this.setStatus({ lastError: undefined, lastSyncAt: new Date().toISOString() });
    } finally {
      this.setStatus({ running: false });
    }
    if (outcome === 'stop' && !signal.aborted) this.scheduleRetry();
  }

  /** Rede ou servidor fora: tenta de novo mais tarde, sem depender de uma transição para online. */
  private scheduleRetry(): void {
    this.clearRetry();
    this.retryTimer = setTimeout(() => {
      this.retryTimer = null;
      void this.requestSync();
    }, this.retryDelayMs);
  }

  private clearRetry(): void {
    if (this.retryTimer) clearTimeout(this.retryTimer);
    this.retryTimer = null;
  }

  private async push(token: string, signal: AbortSignal): Promise<Outcome> {
    const entries = await db.outbox.orderBy('seq').toArray();
    // Pessoas ainda na fila (pendentes ou falhas) não existem no servidor: prontuário e
    // atendimento delas esperam. Enviados antes, voltariam 422 "patient not found".
    const unsynced = new Set(entries.filter((e) => e.entity === 'patient').map((e) => e.entityId));
    for (const entry of entries) {
      if (entry.status !== 'pending') continue;
      if (signal.aborted) return 'stop';
      const seq = entry.seq!;
      if (entry.entity !== 'patient' && unsynced.has(parentOf(entry))) {
        if (entry.lastError !== WAITING_PARENT) await db.outbox.update(seq, { lastError: WAITING_PARENT });
        continue;
      }
      await db.outbox.update(seq, { status: 'sending', attempts: entry.attempts + 1 });
      try {
        await commandFor(entry).execute(token, signal);
        await db.outbox.delete(seq);
        if (entry.entity === 'patient') unsynced.delete(entry.entityId);
      } catch (err) {
        if (err instanceof HttpError && err.status === 409) {
          await db.outbox.delete(seq); // já existe no servidor: o reenvio é idempotente
          if (entry.entity === 'patient') unsynced.delete(entry.entityId);
        } else if (err instanceof HttpError && err.status === 401) {
          await db.outbox.update(seq, { status: 'pending', attempts: entry.attempts });
          return this.unauthorized();
        } else if (err instanceof HttpError && err.status < 500) {
          await db.outbox.update(seq, { status: 'failed', lastError: err.message });
        } else {
          await db.outbox.update(seq, { status: 'pending', lastError: describe(err) });
          this.setStatus({ lastError: describe(err) });
          return 'stop'; // um filho não pode passar na frente do pai que ficou para trás
        }
      }
    }
    return 'ok';
  }

  private async download(token: string, signal: AbortSignal): Promise<Outcome> {
    try {
      const [medications, records, encounters] = await Promise.all([
        listMedications(token, signal),
        listMedicalRecords(token, signal),
        listEncounters(token, signal),
      ]);
      await db.transaction('rw', [db.medications, db.medicalRecords, db.encounters, db.patients], async () => {
        await db.medications.bulkPut(medications);
        await db.medicalRecords.bulkPut(records);
        await db.encounters.bulkPut(encounters);
        // Não há GET /pessoa: as pessoas vêm dos prontuários e atendimentos (só id e nome).
        const known = new Set(await db.patients.toCollection().primaryKeys());
        const people = new Map<string, string>();
        for (const r of records) if (r.patient) people.set(r.patient.id, r.patient.name);
        for (const e of encounters) if (e.patient_name) people.set(e.patient_id, e.patient_name);
        const missing = [...people].filter(([id]) => !known.has(id)).map(([id, name]) => ({ id, name }));
        await db.patients.bulkAdd(missing);
      });

      let logs = await db.logs.limit(LOG_BATCH).toArray();
      while (logs.length > 0) {
        await sendLogs(logs.map(({ id: _, ...entry }) => entry), token, signal);
        await db.logs.bulkDelete(logs.map((l) => l.id!));
        logs = await db.logs.limit(LOG_BATCH).toArray();
      }
      return 'ok';
    } catch (err) {
      if (err instanceof HttpError && err.status === 401) return this.unauthorized();
      this.setStatus({ lastError: describe(err) });
      return 'stop';
    }
  }

  private unauthorized(): Outcome {
    this.setStatus({ needsLogin: true, lastError: 'Sessão expirada: entre de novo.' });
    this.onUnauthorized();
    return 'login';
  }

  private setStatus(patch: Partial<SyncStatus>): void {
    this.status = { ...this.status, ...patch };
    for (const listener of this.listeners) listener(this.status);
  }
}

function parentOf(entry: OutboxEntry): string {
  return (entry.payload as { patient_id: string }).patient_id;
}

/** Entradas em "sending" sem ninguém enviando (aba fechada no meio do envio) voltam para a fila. */
async function recoverStuck(): Promise<void> {
  await db.outbox.where('status').equals('sending').modify({ status: 'pending' });
}

// Trava do sync. Com Web Locks ela vale para todas as abas da mesma origem; sem a API
// (testes em jsdom), vale para este contexto JS.
let localChain: Promise<unknown> = Promise.resolve();

function withSyncLock<T>(fn: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && navigator.locks) return navigator.locks.request(LOCK, fn);
  const run = localChain.then(fn, fn);
  localChain = run.catch(() => undefined);
  return run;
}

function describe(err: unknown): string {
  if (err instanceof HttpError) return err.message;
  if (err instanceof DOMException && err.name === 'AbortError') return 'interrompido (modo offline)';
  return 'sem conexão com o servidor';
}

/** Guarda cada requisição do app como log local, enviado depois em POST /log. */
export function recordRequestsLocally(): void {
  onRequest((r) => {
    if (r.route !== '/log') void db.logs.add(r);
  });
}
