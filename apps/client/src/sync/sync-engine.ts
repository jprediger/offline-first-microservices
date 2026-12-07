import {
  HttpError,
  listEncounters,
  listMedicalRecords,
  listMedications,
  onRequest,
  sendLogs,
} from '@medicalfield/shared';
import { db } from '../db/database.ts';
import { commandFor } from './commands.ts';
import type { ConnectivityMonitor } from './connectivity.ts';

// Invoker dos Commands. Um ciclo de sync:
//   1. envia a outbox em ordem de seq (2xx/409 = feito; outro 4xx = falho, segue;
//      rede/5xx = para e tenta depois; 401 = para e pede login, fila intacta);
//   2. baixa os dados de apoio (GET /medicamento, /prontuario, /atendimento);
//   3. envia os logs locais (POST /log).
// Só um ciclo por vez; um pedido durante o ciclo agenda mais uma volta no fim.

export interface SyncStatus {
  running: boolean;
  needsLogin: boolean;
  lastError?: string;
  lastSyncAt?: string;
}

type Outcome = 'ok' | 'stop' | 'login';

const LOG_BATCH = 1000; // máximo do POST /log

export class SyncEngine {
  status: SyncStatus = { running: false, needsLogin: false };
  private listeners = new Set<(s: SyncStatus) => void>();
  private current: Promise<void> | null = null;
  private again = false;
  private abort = new AbortController();
  private unsubscribe: (() => void) | null = null;

  constructor(
    private readonly monitor: ConnectivityMonitor,
    private readonly getToken: () => string | null,
    private readonly onUnauthorized: () => void,
  ) {}

  /** Recupera entradas presas, passa a observar a conectividade e tenta um sync. */
  async start(): Promise<void> {
    await db.outbox.where('status').equals('sending').modify({ status: 'pending' }); // aba fechada no meio do envio
    this.unsubscribe = this.monitor.subscribe((state) => {
      if (state === 'online') void this.requestSync();
      else this.abort.abort(); // modo offline: nenhuma requisição continua saindo
    });
    await this.requestSync();
  }

  stop(): void {
    this.unsubscribe?.();
    this.unsubscribe = null;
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
    this.abort = new AbortController();
    const signal = this.abort.signal;
    this.setStatus({ running: true });
    try {
      const outcome = (await this.push(token, signal)) === 'ok' ? await this.download(token, signal) : 'stop';
      if (outcome === 'ok') this.setStatus({ lastError: undefined, lastSyncAt: new Date().toISOString() });
    } finally {
      this.setStatus({ running: false });
    }
  }

  private async push(token: string, signal: AbortSignal): Promise<Outcome> {
    const entries = await db.outbox.where('status').equals('pending').sortBy('seq');
    for (const entry of entries) {
      if (signal.aborted) return 'stop';
      const seq = entry.seq!;
      await db.outbox.update(seq, { status: 'sending', attempts: entry.attempts + 1 });
      try {
        await commandFor(entry).execute(token, signal);
        await db.outbox.delete(seq);
      } catch (err) {
        if (err instanceof HttpError && err.status === 409) {
          await db.outbox.delete(seq); // já existe no servidor: o reenvio é idempotente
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
