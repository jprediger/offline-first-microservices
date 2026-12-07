import type { HealthResponse, ServiceName } from './types.ts';
import { uuid } from './uuid.ts';

// As apps chamam sempre caminhos relativos: o admin é servido pelo próprio gateway,
// e o client usa o proxy do servidor do Vite. Assim o navegador nunca faz chamadas
// cross-origin e não é preciso configurar CORS.

export class HttpError extends Error {
  constructor(
    public readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

export interface RequestOptions extends RequestInit {
  token?: string | null;
}

export async function apiFetch<T>(path: string, { token, headers, ...init }: RequestOptions = {}): Promise<T> {
  const res = await fetch(path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      'X-Request-ID': uuid(),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
  });
  if (!res.ok) throw new HttpError(res.status, `${init.method ?? 'GET'} ${path} -> ${res.status}`);
  return (await res.json()) as T;
}

export const SERVICES: readonly ServiceName[] = ['auth', 'clinical', 'document'];

export function getHealth(service: ServiceName): Promise<HealthResponse> {
  return apiFetch<HealthResponse>(`/health/${service}`);
}
