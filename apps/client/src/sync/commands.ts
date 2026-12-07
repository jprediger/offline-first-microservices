import {
  createEncounter,
  createMedicalRecord,
  createPatient,
  type NewEncounter,
  type NewMedicalRecord,
  type NewPatient,
} from '@medicalfield/shared';
import type { OutboxEntry } from '../db/database.ts';

// Command: cada operação feita no dispositivo vira um objeto com tudo para executá-la depois.
// A fila (outbox) guarda só DADOS; o comando é reconstruído da linha na hora de executar.
// Receiver: as funções da API em @medicalfield/shared (POST /pessoa, /prontuario, /atendimento).

export interface SyncCommand {
  execute(token: string, signal: AbortSignal): Promise<unknown>;
}

export class CreatePatientCommand implements SyncCommand {
  constructor(private readonly patient: NewPatient) {}
  execute(token: string, signal: AbortSignal) {
    return createPatient(this.patient, token, signal);
  }
}

export class CreateMedicalRecordCommand implements SyncCommand {
  constructor(private readonly record: NewMedicalRecord) {}
  execute(token: string, signal: AbortSignal) {
    return createMedicalRecord(this.record, token, signal);
  }
}

export class CreateEncounterCommand implements SyncCommand {
  constructor(private readonly encounter: NewEncounter) {}
  execute(token: string, signal: AbortSignal) {
    return createEncounter(this.encounter, token, signal);
  }
}

/** Reconstrói o comando a partir da linha da outbox. */
export function commandFor(entry: OutboxEntry): SyncCommand {
  switch (entry.entity) {
    case 'patient':
      return new CreatePatientCommand(entry.payload as NewPatient);
    case 'medicalRecord':
      return new CreateMedicalRecordCommand(entry.payload as NewMedicalRecord);
    case 'encounter':
      return new CreateEncounterCommand(entry.payload as NewEncounter);
  }
}
