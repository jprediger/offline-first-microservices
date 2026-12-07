import Dexie, { type EntityTable } from 'dexie';

// Banco local embarcado (IndexedDB). As entidades clínicas entram no E9, a partir da modelagem do E1.

export interface OutboxEntry {
  id: string;            // UUID
  operation: 'create' | 'update';
  entity: string;
  payload: unknown;
  createdAt: string;     // ISO-8601
}

export const db = new Dexie('medicalfield') as Dexie & {
  outbox: EntityTable<OutboxEntry, 'id'>;
};

db.version(1).stores({
  outbox: 'id, createdAt',
});
