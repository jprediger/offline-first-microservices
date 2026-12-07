import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { db } from '../src/db/database.ts';
import { ClinicalFacade } from '../src/data/clinical-facade.ts';
import { ConnectivityMonitor } from '../src/sync/connectivity.ts';
import { SyncEngine } from '../src/sync/sync-engine.ts';
import { App } from '../src/ui/App.tsx';
import { resetDb } from './helpers.ts';

const session = {
  token: 'jwt',
  expiresAt: Date.now() + 3_600_000,
  professional: { id: 'p1', registration: 'RES0001', registration_type: 'rescuer', name: 'Bruno Lima', role: 'rescuer' },
};

function mount() {
  const monitor = new ConnectivityMonitor();
  const engine = new SyncEngine(monitor, () => session.token, () => undefined);
  const facade = new ClinicalFacade(engine);
  render(<App monitor={monitor} engine={engine} facade={facade} />);
  return { monitor, facade };
}

beforeEach(async () => {
  localStorage.clear();
  Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => true });
  await resetDb();
  vi.stubGlobal('fetch', vi.fn(async () => {
    throw new TypeError('Failed to fetch');
  }));
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe('client', () => {
  it('sem sessão mostra o login, bloqueado em modo offline', () => {
    localStorage.setItem('medicalfield.simulatedOnline', 'false');
    mount();
    expect((screen.getByRole('button', { name: 'Entrar' }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(/precisa de conexão/)).toBeTruthy();
  });

  it('com a sessão guardada abre direto (recarregar offline) e grava offline na fila', async () => {
    localStorage.setItem('medicalfield.session', JSON.stringify(session));
    localStorage.setItem('medicalfield.simulatedOnline', 'false');
    mount();

    expect(screen.getByText(/Bruno Lima/)).toBeTruthy();
    expect(screen.getByTestId('connectivity').textContent).toContain('Offline');
    fireEvent.click(screen.getByRole('button', { name: 'Criar pessoa' }));
    fireEvent.change(screen.getByLabelText('Nome'), { target: { value: 'Maria' } });
    fireEvent.click(screen.getByRole('button', { name: 'Salvar pessoa' }));

    expect(await screen.findByText(/salva no dispositivo/)).toBeTruthy();
    await waitFor(() => expect(screen.getByText('Pendentes:').textContent).toContain('1'));
    expect(await db.outbox.count()).toBe(1);
    expect(fetch).not.toHaveBeenCalled();
  });

  it('a chave "Simular conectividade" muda o indicador', () => {
    localStorage.setItem('medicalfield.session', JSON.stringify(session));
    mount();
    const toggle = screen.getByLabelText(/Simular conectividade/);
    fireEvent.click(toggle);
    expect(screen.getByTestId('connectivity').textContent).toContain('Offline');
  });
});
