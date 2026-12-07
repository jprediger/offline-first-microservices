import Dexie, { type EntityTable } from 'dexie';
import type { Encounter, MedicalRecord, Medication, NewPatient, RequestRecord } from '@medicalfield/shared';

// Banco local embarcado (IndexedDB). As entidades ficam no formato JSON da API (snake_case),
// o mesmo que vai no corpo dos POST e que volta nos GET do sync.

// Entrada da fila de sincronização: cada linha é um comando (padrão Command), reexecutado nas rotas REST.
export interface OutboxEntry {
  seq?: number;                          // auto-incremento: ordem de execução (pessoa → prontuário → atendimento)
  operation: 'create';                   // a API só cria registros (sem alteração, sem conflito)
  entity: 'patient' | 'medicalRecord' | 'encounter';
  entityId: string;                      // UUID gerado no client, enviado no POST (reenvio → 409)
  payload: unknown;                      // corpo do POST
  createdAt: string;                     // ISO-8601
  status: 'pending' | 'sending' | 'failed';
  attempts: number;
  lastError?: string;
}

// Log de uma requisição feita pelo client, guardado até o próximo POST /log.
export interface LocalLog extends RequestRecord {
  id?: number;
}

export const db = new Dexie('medicalfield') as Dexie & {
  patients: EntityTable<NewPatient, 'id'>;
  medicalRecords: EntityTable<MedicalRecord, 'id'>;
  encounters: EntityTable<Encounter, 'id'>;
  medications: EntityTable<Medication, 'id'>;
  logs: EntityTable<LocalLog, 'id'>;
  outbox: EntityTable<OutboxEntry, 'seq'>;
};

db.version(1).stores({
  outbox: '++seq, status, entity',
});

db.version(2).stores({
  outbox: '++seq, status, entity, entityId',
  patients: 'id, name',
  medicalRecords: 'id, patient_id',
  encounters: 'id, patient_id, started_at',
  medications: 'id, name',
  logs: '++id, request_id',
});
