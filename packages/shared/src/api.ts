import { apiBlob, apiFetch, type RequestRecord } from './http.ts';
import type {
  AccessLogFilter,
  AccessLogPage,
  EmailSent,
  Encounter,
  MedicalRecord,
  Medication,
  NewEncounter,
  NewMedicalRecord,
  NewPatient,
  Professional,
} from './types.ts';

// Uma função por rota da API (ver /docs no gateway). Todas exigem o token, menos o login.

type Token = string | null | undefined;

const post = (body: unknown, token: Token, signal?: AbortSignal) => ({
  method: 'POST',
  body: JSON.stringify(body),
  token,
  signal,
});

export const listProfessionals = (token: Token) => apiFetch<Professional[]>('/profissional', { token });
export const listMedications = (token: Token, signal?: AbortSignal) =>
  apiFetch<Medication[]>('/medicamento', { token, signal });
export const listMedicalRecords = (token: Token, signal?: AbortSignal) =>
  apiFetch<MedicalRecord[]>('/prontuario', { token, signal });
export const listEncounters = (token: Token, signal?: AbortSignal) =>
  apiFetch<Encounter[]>('/atendimento', { token, signal });

export const createPatient = (p: NewPatient, token: Token, signal?: AbortSignal) =>
  apiFetch<unknown>('/pessoa', post(p, token, signal));
export const createMedicalRecord = (r: NewMedicalRecord, token: Token, signal?: AbortSignal) =>
  apiFetch<unknown>('/prontuario', post(r, token, signal));
export const createEncounter = (e: NewEncounter, token: Token, signal?: AbortSignal) =>
  apiFetch<unknown>('/atendimento', post(e, token, signal));

export const downloadReportPdf = (encounterId: string, token: Token) =>
  apiBlob(`/ficha/${encodeURIComponent(encounterId)}/pdf`, { token });
/** Sem `to`, o document envia para o e-mail cadastrado do paciente. */
export const emailReport = (encounterId: string, token: Token, to?: string) =>
  apiFetch<EmailSent>(`/ficha/${encodeURIComponent(encounterId)}/email`, post(to ? { to } : {}, token));

export const sendLogs = (entries: RequestRecord[], token: Token, signal?: AbortSignal) =>
  apiFetch<{ received: number; inserted: number; duplicates: number }>('/log', post({ entries }, token, signal));

export function listAccessLogs(filter: AccessLogFilter, token: Token): Promise<AccessLogPage> {
  const query = new URLSearchParams();
  for (const [k, v] of Object.entries(filter)) if (v !== undefined && v !== '') query.set(k, String(v));
  const qs = query.toString();
  return apiFetch<AccessLogPage>(qs ? `/log?${qs}` : '/log', { token });
}
