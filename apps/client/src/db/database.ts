import Dexie, { type EntityTable } from 'dexie';

// Banco local embarcado (IndexedDB). As entidades clínicas entram no E9, espelhando docs/modelagem-db.md.

// Entrada da fila de sincronização: cada linha é um comando (padrão Command) a executar no sync.
export interface OutboxEntry {
  seq?: number;                          // auto-incremento: ordem de execução (pessoa → prontuário → atendimento)
  commandId: string;                     // UUID: chave de idempotência no POST /sync/push
  operation: 'create' | 'update';
  entity: 'patient' | 'medicalRecord' | 'encounter' | 'assessment' | 'medicationAdministration';
  entityId: string;                      // UUID do registro
  payload: unknown;
  baseVersion?: number;                  // versão conhecida pelo client (detecção de conflito em updates)
  createdAt: string;                     // ISO-8601
  status: 'pending' | 'sending' | 'failed';
  attempts: number;
  lastError?: string;
}

export const db = new Dexie('medicalfield') as Dexie & {
  outbox: EntityTable<OutboxEntry, 'seq'>;
};

db.version(1).stores({
  outbox: '++seq, &commandId, status, entity',
});
