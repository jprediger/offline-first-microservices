import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { LoginScreen } from '../src/index.ts';

const professional = { id: 'p1', registration: 'RES0001', registration_type: 'rescuer', name: 'Bruno Lima', role: 'rescuer' };

beforeEach(() => localStorage.clear());
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

function stubLogin(response: () => Response) {
  const fetch = vi.fn(async (_url: string, _init: RequestInit) => response());
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

async function fill(registration: string, password: string) {
  await userEvent.type(screen.getByLabelText(/Registro/), registration);
  await userEvent.type(screen.getByLabelText('Senha'), password);
  await userEvent.click(screen.getByRole('button', { name: 'Entrar' }));
}

describe('LoginScreen', () => {
  it('mostra o nome do app e entra com o registro sem espaços', async () => {
    const fetch = stubLogin(() => Response.json({ access_token: 'jwt', token_type: 'Bearer', expires_in: 60, professional }));
    const onLogin = vi.fn();
    render(<LoginScreen appName="MedicalField" appSubtitle="Portal" onLogin={onLogin} />);
    expect(screen.getAllByText('MedicalField').length).toBeGreaterThan(0);

    await fill('  RES0001 ', 'segredo');
    await waitFor(() => expect(onLogin).toHaveBeenCalled());
    expect(onLogin.mock.calls[0][0]).toMatchObject({ token: 'jwt', professional: { name: 'Bruno Lima' } });
    expect(JSON.parse(fetch.mock.calls[0][1].body as string)).toEqual({ registration: 'RES0001', password: 'segredo' });
  });

  it('401 vira "Registro ou senha inválidos."', async () => {
    stubLogin(() => Response.json({ error: 'invalid credentials' }, { status: 401 }));
    render(<LoginScreen appName="MedicalField" appSubtitle="Portal" onLogin={vi.fn()} />);
    await fill('X', 'y');
    expect(await screen.findByText('Registro ou senha inválidos.')).toBeTruthy();
  });

  it('sem rede vira "Sem conexão com o servidor."', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => {
      throw new TypeError('Failed to fetch');
    }));
    render(<LoginScreen appName="MedicalField" appSubtitle="Portal" onLogin={vi.fn()} />);
    await fill('X', 'y');
    expect(await screen.findByText('Sem conexão com o servidor.')).toBeTruthy();
  });

  it('bloqueado: desabilita o botão e mostra o motivo; mostra o aviso e o conteúdo extra', () => {
    render(
      <LoginScreen
        appName="MedicalField"
        appSubtitle="Socorrista"
        onLogin={vi.fn()}
        blockedReason="O login precisa de conexão."
        notice="Sessão expirada."
      >
        <span>chave de conectividade</span>
      </LoginScreen>,
    );
    expect((screen.getByRole('button', { name: 'Entrar' }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText('O login precisa de conexão.')).toBeTruthy();
    expect(screen.getByText('Sessão expirada.')).toBeTruthy();
    expect(screen.getByText('chave de conectividade')).toBeTruthy();
  });
});
