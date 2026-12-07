import { afterEach, describe, expect, it, vi } from 'vitest';
import { clearSession, loadSession, login } from '../src/index.ts';

const professional = { id: 'p1', registration: 'RES0001', registration_type: 'rescuer', name: 'Bruno', role: 'rescuer' };

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
  clearSession();
});

describe('sessão', () => {
  it('login guarda o token no localStorage (sobrevive a recarregar a página)', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      Response.json({ access_token: 'jwt', token_type: 'Bearer', expires_in: 3600, professional }),
    ));
    const session = await login('RES0001', 'x');

    expect(session.token).toBe('jwt');
    expect(loadSession()).toEqual(session);
    expect(localStorage.getItem('medicalfield.session')).toContain('jwt');
  });

  it('sessão vencida não é carregada', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      Response.json({ access_token: 'jwt', token_type: 'Bearer', expires_in: 60, professional }),
    ));
    await login('RES0001', 'x');
    vi.useFakeTimers();
    vi.setSystemTime(Date.now() + 61_000);
    expect(loadSession()).toBeNull();
  });

  it('login recusado não guarda nada', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => Response.json({ error: 'invalid credentials' }, { status: 401 })));
    await expect(login('RES0001', 'errada')).rejects.toMatchObject({ status: 401 });
    expect(loadSession()).toBeNull();
  });
});
