import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { db } from '../src/db/database.ts';
import { ConnectivityMonitor } from '../src/sync/connectivity.ts';
import { SyncEngine, WAITING_PARENT } from '../src/sync/sync-engine.ts';
import { ClinicalFacade } from '../src/data/clinical-facade.ts';
import { created, fakeApi, networkError, resetDb, status } from './helpers.ts';

const pullRoutes = {
  'GET /medicamento': () => Response.json([{ id: 'm1', name: 'AAS', active_ingredient: null, presentation: null, default_route: 'oral' }]),
  'GET /prontuario': () => Response.json([{ id: 'r9', patient_id: 'p9', patient: { id: 'p9', name: 'Ana', birth_date: null, estimated_age: null, sex: 'female' } }]),
  'GET /atendimento': () => Response.json([{ id: 'e9', patient_id: 'p9', patient_name: 'Ana', started_at: '2026-12-01T10:00:00Z', recorded_at: '2026-12-01T10:00:00Z', chief_complaint: 'Queda', triage_protocol: 'start', triage_color: 'green', assessments: [], medication_administrations: [] }]),
  'POST /log': (b: any) => Response.json({ received: b.entries.length, inserted: b.entries.length, duplicates: 0 }),
};

let monitor: ConnectivityMonitor;
let onUnauthorized: ReturnType<typeof vi.fn<() => void>>;
let engine: SyncEngine;
let facade: ClinicalFacade;
let token: string | null;

async function enqueueThree() {
  // A fachada só enfileira; o engine dela é um falso para o teste controlar quando sincronizar.
  const f = new ClinicalFacade({ requestSync: () => undefined });
  const p = await f.createPatient({ name: 'Maria' });
  const r = await f.createMedicalRecord({ patient_id: p.id, blood_type: 'O+' });
  const e = await f.createEncounter({
    patient_id: p.id,
    started_at: '2026-12-07T10:00:00Z',
    chief_complaint: 'Dor',
    triage_protocol: 'manchester',
    triage_color: 'yellow',
    assessments: [],
    medication_administrations: [],
  });
  return { p, r, e };
}

beforeEach(async () => {
  localStorage.clear();
  Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => true });
  await resetDb();
  monitor = new ConnectivityMonitor();
  token = 'jwt';
  onUnauthorized = vi.fn<() => void>();
  engine = new SyncEngine(monitor, () => token, onUnauthorized);
  facade = new ClinicalFacade(engine);
});

afterEach(() => {
  engine.stop();
  vi.unstubAllGlobals();
});

describe('SyncEngine (invoker dos Commands)', () => {
  it('envia a fila em ordem de seq com o UUID do client e esvazia nos 2xx e 409', async () => {
    const { p, r, e } = await enqueueThree();
    const api = fakeApi({ 'POST /pessoa': created, 'POST /prontuario': status(409), 'POST /atendimento': created, ...pullRoutes });

    await engine.requestSync();

    const posts = api.calls.filter((c) => c.method === 'POST' && c.route !== '/log');
    expect(posts.map((c) => [c.route, c.body.id])).toEqual([
      ['/pessoa', p.id],
      ['/prontuario', r.id],
      ['/atendimento', e.id],
    ]);
    expect(posts[0].auth).toBe('Bearer jwt');
    expect(await db.outbox.count()).toBe(0);
  });

  it('outro 4xx marca como falho e segue com os próximos', async () => {
    await enqueueThree();
    fakeApi({ 'POST /pessoa': created, 'POST /prontuario': status(422), 'POST /atendimento': created, ...pullRoutes });

    await engine.requestSync();

    const left = await db.outbox.orderBy('seq').toArray();
    expect(left.map((x) => [x.entity, x.status, x.attempts, x.lastError])).toEqual([['medicalRecord', 'failed', 1, 'erro 422']]);
  });

  it('pessoa falha: prontuário e atendimento dela esperam na fila, sem POST; reenviada, saem juntos', async () => {
    await enqueueThree();
    const api = fakeApi({ 'POST /pessoa': status(400), 'POST /prontuario': created, 'POST /atendimento': created, ...pullRoutes });

    await engine.requestSync();

    expect(api.calls.filter((c) => c.method === 'POST').map((c) => c.route)).not.toContain('/prontuario');
    expect(api.calls.filter((c) => c.method === 'POST').map((c) => c.route)).not.toContain('/atendimento');
    const left = await db.outbox.orderBy('seq').toArray();
    expect(left.map((x) => [x.entity, x.status, x.attempts, x.lastError])).toEqual([
      ['patient', 'failed', 1, 'erro 400'],
      ['medicalRecord', 'pending', 0, WAITING_PARENT],
      ['encounter', 'pending', 0, WAITING_PARENT],
    ]);

    fakeApi({ 'POST /pessoa': created, 'POST /prontuario': created, 'POST /atendimento': created, ...pullRoutes });
    await facade.retryFailed();
    await vi.waitFor(async () => expect(await db.outbox.count()).toBe(0));
  });

  it('duas abas: o prontuário só sai depois que a pessoa foi criada no servidor', async () => {
    await enqueueThree();
    const otherTab = new SyncEngine(monitor, () => token, onUnauthorized);
    const created_ = new Set<string>();
    let release!: () => void;
    const slow = new Promise<void>((r) => (release = r));
    const api = fakeApi({
      'POST /pessoa': async (b) => {
        await slow;
        created_.add(b.id);
        return created();
      },
      'POST /prontuario': (b) => (created_.has(b.patient_id) ? created() : status(422)()),
      'POST /atendimento': (b) => (created_.has(b.patient_id) ? created() : status(422)()),
      ...pullRoutes,
    });

    const both = Promise.all([engine.requestSync(), otherTab.requestSync()]);
    await vi.waitFor(() => expect(api.calls.some((c) => c.route === '/pessoa')).toBe(true));
    release();
    await both;

    expect(api.calls.filter((c) => c.route === '/pessoa')).toHaveLength(1);
    expect(await db.outbox.count()).toBe(0);
  });

  it('parou por rede fora: tenta de novo sozinho, sem esperar uma transição online', async () => {
    engine.stop();
    engine = new SyncEngine(monitor, () => token, onUnauthorized, 20);
    await enqueueThree();
    let down = true;
    fakeApi({
      'POST /pessoa': () => (down ? networkError() : created()),
      'POST /prontuario': created,
      'POST /atendimento': created,
      ...pullRoutes,
    });

    await engine.start();
    expect(await db.outbox.count()).toBe(3);
    expect(engine.status.lastError).toBe('sem conexão com o servidor');

    down = false;
    await vi.waitFor(async () => expect(await db.outbox.count()).toBe(0));
    expect(engine.status.lastError).toBeUndefined();
  });

  it('offline não fica tentando de novo', async () => {
    engine.stop();
    engine = new SyncEngine(monitor, () => token, onUnauthorized, 20);
    await enqueueThree();
    const api = fakeApi({ 'POST /pessoa': networkError, ...pullRoutes });

    await engine.start();
    monitor.setSimulatedOnline(false);
    const before = api.calls.length;
    await new Promise((r) => setTimeout(r, 80));

    expect(api.calls.length).toBe(before);
  });

  it.each([
    ['5xx', status(503)],
    ['erro de rede', networkError],
  ])('%s para o ciclo e mantém a fila para tentar depois', async (_, failure) => {
    await enqueueThree();
    const api = fakeApi({ 'POST /pessoa': created, 'POST /prontuario': failure, ...pullRoutes });

    await engine.requestSync();

    const left = await db.outbox.orderBy('seq').toArray();
    expect(left.map((x) => [x.entity, x.status])).toEqual([
      ['medicalRecord', 'pending'],
      ['encounter', 'pending'],
    ]);
    expect(left[0].lastError).toBeTruthy();
    expect(api.calls.some((c) => c.route === '/atendimento')).toBe(false); // filho não passa na frente do pai
    expect(api.calls.some((c) => c.method === 'GET')).toBe(false);
  });

  it('401 para, pede login de novo e não mexe na fila', async () => {
    await enqueueThree();
    fakeApi({ 'POST /pessoa': status(401), ...pullRoutes });

    await engine.requestSync();

    const left = await db.outbox.orderBy('seq').toArray();
    expect(left.map((x) => [x.status, x.attempts])).toEqual([
      ['pending', 0],
      ['pending', 0],
      ['pending', 0],
    ]);
    expect(onUnauthorized).toHaveBeenCalledOnce();
    expect(engine.status.needsLogin).toBe(true);
  });

  it('depois de enviar, baixa os dados de apoio e envia os logs locais', async () => {
    await db.logs.add({ timestamp: '2026-12-07T10:00:00.000Z', service: 'clinical', method: 'POST', route: '/pessoa', status: null, duration_ms: null, request_id: 'offline-1' });
    const api = fakeApi(pullRoutes);

    await engine.requestSync();

    expect(await db.medications.get('m1')).toMatchObject({ name: 'AAS' });
    expect(await db.medicalRecords.get('r9')).toMatchObject({ patient_id: 'p9' });
    expect(await db.encounters.get('e9')).toMatchObject({ chief_complaint: 'Queda' });
    expect(await db.patients.get('p9')).toMatchObject({ name: 'Ana' });
    const sent = api.calls.find((c) => c.route === '/log')!;
    expect(sent.body.entries.map((x: any) => x.request_id)).toContain('offline-1');
    expect(await db.logs.where('request_id').equals('offline-1').count()).toBe(0);
  });

  it('não sincroniza offline nem sem login', async () => {
    await enqueueThree();
    const api = fakeApi(pullRoutes);
    monitor.setSimulatedOnline(false);
    await engine.requestSync();
    monitor.setSimulatedOnline(true);
    engine.stop(); // sem o observer, para testar só o "sem login"
    token = null;
    await engine.requestSync();

    expect(api.calls).toEqual([]);
    expect(await db.outbox.count()).toBe(3);
  });

  it('sincroniza sozinho na transição offline → online', async () => {
    await enqueueThree();
    fakeApi({ 'POST /pessoa': created, 'POST /prontuario': created, 'POST /atendimento': created, ...pullRoutes });
    monitor.setSimulatedOnline(false);
    await engine.start();

    monitor.setSimulatedOnline(true);
    await vi.waitFor(async () => expect(await db.outbox.count()).toBe(0));
  });

  it('um sync por vez: pedidos durante o envio não repetem os POST', async () => {
    await enqueueThree();
    const api = fakeApi({ 'POST /pessoa': created, 'POST /prontuario': created, 'POST /atendimento': created, ...pullRoutes });

    await Promise.all([engine.requestSync(), engine.requestSync(), engine.requestSync()]);

    expect(api.calls.filter((c) => c.route === '/pessoa')).toHaveLength(1);
  });

  it('ao iniciar, entradas presas em "sending" voltam para "pending"', async () => {
    await enqueueThree();
    await db.outbox.toCollection().modify({ status: 'sending' });
    monitor.setSimulatedOnline(false);
    await engine.start();
    expect((await db.outbox.toArray()).every((x) => x.status === 'pending')).toBe(true);
  });

  it('a fachada pede sync ao gravar: online, o registro sai na hora', async () => {
    fakeApi({ 'POST /pessoa': created, ...pullRoutes });
    await facade.createPatient({ name: 'João' });
    await vi.waitFor(async () => expect(await db.outbox.count()).toBe(0));
  });
});
