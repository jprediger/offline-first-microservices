import type { HealthResponse, ServiceName } from './types.ts';
import { uuid } from './uuid.ts';

// As apps chamam sempre caminhos relativos: o admin é servido pelo próprio gateway,
// e o client usa o proxy do servidor do Vite. Assim o navegador nunca faz chamadas
// cross-origin e não é preciso configurar CORS.

/** Resposta HTTP de erro. A mensagem vem do corpo `{"error", "details"}` dos serviços. */
export class HttpError extends Error {
  constructor(
    public readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

/** Uma requisição feita pelo app, no formato de `POST /log` (contrato de log). */
export interface RequestRecord {
  timestamp: string;
  service: ServiceName;
  method: string;
  route: string;
  status: number | null;
  duration_ms: number | null;
  request_id: string;
}

let requestListener: ((r: RequestRecord) => void) | null = null;

/** Registra quem quer saber de cada requisição (o client guarda como log local). */
export function onRequest(listener: ((r: RequestRecord) => void) | null): void {
  requestListener = listener;
}

export function serviceOf(route: string): ServiceName {
  if (/^\/(auth|profissional)(\/|$)/.test(route)) return 'auth';
  if (/^\/(ficha|log)(\/|$)/.test(route)) return 'document';
  return 'clinical';
}

export interface RequestOptions extends RequestInit {
  token?: string | null;
}

async function request(path: string, { token, headers, ...init }: RequestOptions): Promise<Response> {
  const requestId = uuid();
  const started = Date.now();
  const record = (status: number | null) => {
    const route = path.split('?', 1)[0];
    requestListener?.({
      timestamp: new Date(started).toISOString(),
      service: serviceOf(route),
      method: (init.method ?? 'GET').toUpperCase(),
      route,
      status,
      duration_ms: status === null ? null : Date.now() - started,
      request_id: requestId,
    });
  };
  let res: Response;
  try {
    res = await fetch(path, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        'X-Request-ID': requestId,
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...headers,
      },
    });
  } catch (err) {
    record(null); // sem resposta: rede fora ou requisição abortada
    throw err;
  }
  record(res.status);
  if (!res.ok) throw new HttpError(res.status, await errorMessage(res));
  return res;
}

async function errorMessage(res: Response): Promise<string> {
  try {
    const body = (await res.json()) as { error?: string; details?: string[] };
    if (body.error) return body.details?.length ? `${body.error}: ${body.details.join('; ')}` : body.error;
  } catch {
    // corpo vazio ou não-JSON (ex.: 502 do gateway)
  }
  return `HTTP ${res.status}`;
}

/** Requisição JSON. Resposta sem corpo devolve `undefined`. */
export async function apiFetch<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const text = await (await request(path, options)).text();
  return (text ? JSON.parse(text) : undefined) as T;
}

/** Requisição com resposta binária (ex.: o PDF da ficha). */
export async function apiBlob(path: string, options: RequestOptions = {}): Promise<Blob> {
  return (await request(path, options)).blob();
}

export const SERVICES: readonly ServiceName[] = ['auth', 'clinical', 'document'];

export function getHealth(service: ServiceName): Promise<HealthResponse> {
  return apiFetch<HealthResponse>(`/health/${service}`);
}
