import { beforeEach, describe, expect, it, vi } from 'vitest';
import { db } from '../src/db/database.ts';
import { ValidationError } from '@medicalfield/shared';
import { ClinicalFacade } from '../src/data/clinical-facade.ts';
import { resetDb } from './helpers.ts';

let requestSync: ReturnType<typeof vi.fn<() => void>>;
let facade: ClinicalFacade;

beforeEach(async () => {
  await resetDb();
  requestSync = vi.fn<() => void>();
  facade = new ClinicalFacade({ requestSync });
});

describe('ClinicalFacade: validação antes de gravar', () => {
  it('atendimento com dado que o servidor negaria não grava nem entra na fila', async () => {
    const p = await facade.createPatient({ name: 'Maria' });
    requestSync.mockClear();
    const attempt = facade.createEncounter({
      patient_id: p.id,
      started_at: '2026-12-07T10:00:00.000Z',
      chief_complaint: 'Febre',
      triage_protocol: 'manchester',
      triage_color: 'yellow',
      assessments: [{ measured_at: '2026-12-07T10:00:00.000Z', temperature: 50 }],
      medication_administrations: [],
    });

    await expect(attempt).rejects.toBeInstanceOf(ValidationError);
    await expect(attempt).rejects.toMatchObject({ errors: { 'assessments[0].temperature': 'Deve estar entre 25 e 45.' } });
    expect(await db.encounters.count()).toBe(0);
    expect(await db.outbox.count()).toBe(1); // só a pessoa
    expect(requestSync).not.toHaveBeenCalled();
  });

  it('pessoa e prontuário inválidos também são recusados', async () => {
    await expect(facade.createPatient({ name: '', cpf: '123' })).rejects.toMatchObject({
      errors: { name: 'Obrigatório.', cpf: 'O CPF tem 11 dígitos.' },
    });
    await expect(facade.createMedicalRecord({ patient_id: '' })).rejects.toBeInstanceOf(ValidationError);
    expect(await db.outbox.count()).toBe(0);
  });
});

describe('ClinicalFacade', () => {
  it('cria a pessoa local com UUID, enfileira o comando e pede sync', async () => {
    const p = await facade.createPatient({ name: 'Maria', sex: 'female' });

    expect(p.id).toMatch(/^[0-9a-f-]{36}$/);
    expect(await db.patients.get(p.id)).toEqual(p);
    const [entry] = await db.outbox.toArray();
    expect(entry).toMatchObject({ operation: 'create', entity: 'patient', entityId: p.id, payload: p, status: 'pending', attempts: 0 });
    expect(requestSync).toHaveBeenCalledOnce();
  });

  it('atendimento ganha UUIDs nas avaliações e medicações, recorded_at e o nome do paciente', async () => {
    const p = await facade.createPatient({ name: 'Maria' });
    await db.medications.add({ id: 'm1', name: 'AAS', active_ingredient: null, presentation: null, default_route: 'oral' });
    const e = await facade.createEncounter({
      patient_id: p.id,
      started_at: '2026-12-07T10:00:00.000Z',
      chief_complaint: 'Dor torácica',
      triage_protocol: 'manchester',
      triage_color: 'orange',
      assessments: [{ measured_at: '2026-12-07T10:01:00.000Z', heart_rate: 110 }],
      medication_administrations: [{ medication_id: 'm1', administered_at: '2026-12-07T10:02:00.000Z', dose: 100, dose_unit: 'mg', route: 'oral' }],
    });

    expect(e.assessments[0].id).toMatch(/^[0-9a-f-]{36}$/);
    expect(e.medication_administrations[0].id).toMatch(/^[0-9a-f-]{36}$/);
    expect(e.recorded_at).toBeTruthy();
    const local = await db.encounters.get(e.id);
    expect(local).toMatchObject({ patient_name: 'Maria' });
    expect(local!.medication_administrations[0].medication_name).toBe('AAS');
    // O corpo do POST segue o NewEncounter, sem os campos só de exibição.
    const entry = await db.outbox.where('entityId').equals(e.id).first();
    expect(entry!.payload).not.toHaveProperty('patient_name');
    expect((entry!.payload as any).medication_administrations[0]).not.toHaveProperty('medication_name');
  });

  it('a gravação local e o comando são atômicos (falha em um desfaz o outro)', async () => {
    await db.patients.add({ id: 'dup', name: 'X' });
    vi.spyOn(crypto, 'randomUUID').mockReturnValue('dup' as `${string}-${string}-${string}-${string}-${string}`);
    Object.defineProperty(globalThis, 'isSecureContext', { configurable: true, value: true });

    await expect(facade.createPatient({ name: 'Y' })).rejects.toThrow();
    expect(await db.outbox.count()).toBe(0);
    vi.restoreAllMocks();
  });

  it('tentar de novo devolve os itens falhos para a fila', async () => {
    const p = await facade.createPatient({ name: 'Maria' });
    await db.outbox.where('entityId').equals(p.id).modify({ status: 'failed', lastError: 'x' });
    await facade.retryFailed();
    expect((await db.outbox.toArray())[0].status).toBe('pending');
    expect(requestSync).toHaveBeenCalledTimes(2);
  });
});
