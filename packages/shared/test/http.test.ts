import { afterEach, describe, expect, it, vi } from 'vitest';
import { HttpError, apiBlob, apiFetch, onRequest, type RequestRecord } from '../src/index.ts';

function mockFetch(impl: (url: string, init: RequestInit) => Promise<Response>) {
  const fn = vi.fn(impl);
  vi.stubGlobal('fetch', fn);
  return fn;
}

afterEach(() => {
  vi.unstubAllGlobals();
  onRequest(null);
});

describe('apiFetch', () => {
  it('envia o token e um X-Request-ID e devolve o JSON', async () => {
    const fetch = mockFetch(async () => Response.json([{ id: 'm1' }]));
    const data = await apiFetch<{ id: string }[]>('/medicamento', { token: 'abc' });

    expect(data).toEqual([{ id: 'm1' }]);
    const headers = fetch.mock.calls[0][1].headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer abc');
    expect(headers['X-Request-ID']).toMatch(/^[0-9a-f-]{36}$/);
  });

  it('erro HTTP vira HttpError com o status e a mensagem do servidor', async () => {
    mockFetch(async () => Response.json({ error: 'invalid request', details: ['name: is required'] }, { status: 400 }));
    const err = (await apiFetch('/pessoa', { method: 'POST', body: '{}' }).catch((e) => e)) as HttpError;

    expect(err).toBeInstanceOf(HttpError);
    expect(err.status).toBe(400);
    expect(err.message).toBe('invalid request: name: is required');
  });

  it('resposta sem corpo devolve undefined', async () => {
    mockFetch(async () => new Response(null, { status: 204 }));
    expect(await apiFetch('/x')).toBeUndefined();
  });

  it('avisa o ouvinte de cada requisição, com status null quando não houve resposta', async () => {
    const seen: RequestRecord[] = [];
    onRequest((r) => seen.push(r));
    mockFetch(async () => Response.json({}, { status: 201 }));
    await apiFetch('/pessoa?x=1', { method: 'POST' });
    mockFetch(async () => {
      throw new TypeError('Failed to fetch');
    });
    await expect(apiFetch('/atendimento')).rejects.toThrow(TypeError);

    expect(seen.map((r) => [r.method, r.route, r.service, r.status])).toEqual([
      ['POST', '/pessoa', 'clinical', 201],
      ['GET', '/atendimento', 'clinical', null],
    ]);
    expect(seen[1].duration_ms).toBeNull();
    expect(seen[0].request_id).toMatch(/^[0-9a-f-]{36}$/);
  });
});

describe('apiBlob', () => {
  it('baixa o corpo binário', async () => {
    mockFetch(async () => new Response('%PDF', { headers: { 'Content-Type': 'application/pdf' } }));
    const blob = await apiBlob('/ficha/1/pdf', { token: 't' });
    expect(await blob.text()).toBe('%PDF');
  });
});
