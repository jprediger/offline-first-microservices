import {
  uuid,
  type Encounter,
  type MedicalRecord,
  type NewAssessment,
  type NewEncounter,
  type NewMedicalRecord,
  type NewMedicationAdministration,
  type NewPatient,
} from '@medicalfield/shared';
import { db, type OutboxEntry } from '../db/database.ts';

// Facade: o único ponto que as telas usam para gravar e ler dados clínicos.
// Toda gravação é local + comando na outbox, na MESMA transação do Dexie, e depois um
// pedido de sync. Quem decide se há rede é o SyncEngine: online o registro sai na hora,
// offline espera na fila.

export type NewPatientInput = Omit<NewPatient, 'id'>;
export type NewMedicalRecordInput = Omit<NewMedicalRecord, 'id'>;
export type NewEncounterInput = Omit<NewEncounter, 'id' | 'recorded_at' | 'assessments' | 'medication_administrations'> & {
  assessments: Omit<NewAssessment, 'id'>[];
  medication_administrations: Omit<NewMedicationAdministration, 'id' | 'medication_name'>[];
};

interface SyncRequester {
  requestSync(): unknown;
}

export class ClinicalFacade {
  constructor(private readonly sync: SyncRequester) {}

  async createPatient(input: NewPatientInput): Promise<NewPatient> {
    const patient: NewPatient = { ...input, id: uuid() };
    await this.saveAndEnqueue('patient', patient.id, patient, () => db.patients.add(patient));
    return patient;
  }

  async createMedicalRecord(input: NewMedicalRecordInput): Promise<NewMedicalRecord> {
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
