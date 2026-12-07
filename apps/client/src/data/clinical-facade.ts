import {
  ValidationError,
  uuid,
  validateEncounter,
  validateMedicalRecord,
  validatePatient,
  type Encounter,
  type EncounterDraft,
  type FieldErrors,
  type MedicalRecord,
  type MedicalRecordDraft,
  type NewEncounter,
  type NewMedicalRecord,
  type NewPatient,
  type PatientDraft,
} from '@medicalfield/shared';
import { db, type OutboxEntry } from '../db/database.ts';

// Facade: o único ponto que as telas usam para gravar e ler dados clínicos.
// Toda gravação é local + comando na outbox, na MESMA transação do Dexie, e depois um
// pedido de sync. Quem decide se há rede é o SyncEngine: online o registro sai na hora,
// offline espera na fila.
// Antes de gravar, valida com as regras do servidor (packages/shared/src/validation.ts):
// um registro que o servidor negaria nunca entra na fila; a tela mostra o erro na hora.

export type NewPatientInput = PatientDraft;
export type NewMedicalRecordInput = MedicalRecordDraft;
export type NewEncounterInput = EncounterDraft;

interface SyncRequester {
  requestSync(): unknown;
}

function ensureValid(errors: FieldErrors): void {
  if (Object.keys(errors).length > 0) throw new ValidationError(errors);
}

export class ClinicalFacade {
  constructor(private readonly sync: SyncRequester) {}

  async createPatient(input: NewPatientInput): Promise<NewPatient> {
    ensureValid(validatePatient(input));
    const patient: NewPatient = { ...input, id: uuid() };
    await this.saveAndEnqueue('patient', patient.id, patient, () => db.patients.add(patient));
    return patient;
  }

  async createMedicalRecord(input: NewMedicalRecordInput): Promise<NewMedicalRecord> {
    ensureValid(validateMedicalRecord(input));
    const record: NewMedicalRecord = { ...input, id: uuid() };
    const patient = await db.patients.get(record.patient_id);
    const local: MedicalRecord = {
      ...record,
      patient: patient && { id: patient.id, name: patient.name, birth_date: null, estimated_age: null, sex: patient.sex ?? 'unknown' },
    };
    await this.saveAndEnqueue('medicalRecord', record.id, record, () => db.medicalRecords.add(local));
    return record;
  }

  async createEncounter(input: NewEncounterInput): Promise<NewEncounter> {
    ensureValid(validateEncounter(input));
    const encounter: NewEncounter = {
      ...input,
      id: uuid(),
      recorded_at: new Date().toISOString(),
      assessments: input.assessments.map((a) => ({ ...a, id: uuid() })),
      medication_administrations: input.medication_administrations.map((m) => ({ ...m, id: uuid() })),
    };
    // Cópia local com os nomes, para a tela mostrar sem rede.
    const patient = await db.patients.get(encounter.patient_id);
    const medications = await db.medications.bulkGet(encounter.medication_administrations.map((m) => m.medication_id));
    const local: Encounter = {
      ...encounter,
      patient_name: patient?.name,
      medication_administrations: encounter.medication_administrations.map((m, i) => ({
        ...m,
        medication_name: medications[i]?.name,
      })),
    };
    await this.saveAndEnqueue('encounter', encounter.id, encounter, () => db.encounters.add(local));
    return encounter;
  }

  /** Devolve os itens falhos para a fila (ex.: depois de corrigir um dado no servidor). */
  async retryFailed(): Promise<void> {
    await db.outbox.where('status').equals('failed').modify({ status: 'pending', lastError: undefined });
    this.sync.requestSync();
  }

  patients = () => db.patients.orderBy('name').toArray();
  medications = () => db.medications.orderBy('name').toArray();
  medicalRecords = () => db.medicalRecords.toArray();
  encounters = () => db.encounters.orderBy('started_at').reverse().toArray();
  outbox = () => db.outbox.orderBy('seq').toArray();

  private async saveAndEnqueue(
    entity: OutboxEntry['entity'],
    entityId: string,
    payload: unknown,
    save: () => Promise<unknown>,
  ): Promise<void> {
    await db.transaction('rw', [db.patients, db.medicalRecords, db.encounters, db.outbox], async () => {
      await save();
      await db.outbox.add({
        operation: 'create',
        entity,
        entityId,
        payload,
        createdAt: new Date().toISOString(),
        status: 'pending',
        attempts: 0,
      });
    });
    this.sync.requestSync();
  }
}
