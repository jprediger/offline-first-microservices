import { apiFetch } from './http.ts';
import type { LoginProfessional } from './types.ts';

// Sessão do profissional no localStorage: recarregar a página (mesmo offline) mantém o login.

export interface Session {
  token: string;
  expiresAt: number; // epoch em ms
  professional: LoginProfessional;
}

interface LoginResponse {
  access_token: string;
  token_type: 'Bearer';
  expires_in: number;
  professional: LoginProfessional;
}

const KEY = 'medicalfield.session';

export async function login(registration: string, password: string): Promise<Session> {
  const res = await apiFetch<LoginResponse>('/auth/login', {
    method: 'POST',
    body: JSON.stringify({ registration, password }),
  });
  const session: Session = {
    token: res.access_token,
    expiresAt: Date.now() + res.expires_in * 1000,
    professional: res.professional,
  };
  localStorage.setItem(KEY, JSON.stringify(session));
  return session;
}

/** A sessão guardada, ou `null` se não houver ou se o token já venceu. */
export function loadSession(): Session | null {
  try {
    const session = JSON.parse(localStorage.getItem(KEY) ?? 'null') as Session | null;
    return session && session.expiresAt > Date.now() ? session : null;
  } catch {
    return null;
  }
}

export function clearSession(): void {
  localStorage.removeItem(KEY);
}
