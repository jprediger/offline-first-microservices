import { vi } from 'vitest';
import { db } from '../src/db/database.ts';

export type Handler = (body: any) => Response | Promise<Response>;

/** fetch falso por "MÉTODO /rota". Guarda as chamadas (método, rota, corpo). */
export function fakeApi(routes: Record<string, Handler>) {
  const calls: { method: string; route: string; body: any; auth: string | undefined }[] = [];
  const fetch = vi.fn(async (url: string, init: RequestInit = {}) => {
    const method = init.method ?? 'GET';
    const route = url.split('?')[0];
    const body = init.body ? JSON.parse(init.body as string) : undefined;
    calls.push({ method, route, body, auth: (init.headers as Record<string, string>)?.Authorization });
    const handler = routes[`${method} ${route}`];
    if (!handler) return Response.json({ error: 'not found' }, { status: 404 });
    return handler(body);
  });
  vi.stubGlobal('fetch', fetch);
  return { calls, fetch };
}

export const created = () => Response.json({}, { status: 201 });
export const status = (code: number) => () => Response.json({ error: `erro ${code}` }, { status: code });
export const networkError = () => {
  throw new TypeError('Failed to fetch');
};

export async function resetDb() {
  await Promise.all(db.tables.map((t) => t.clear()));
}
