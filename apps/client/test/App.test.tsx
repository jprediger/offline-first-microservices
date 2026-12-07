import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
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

function mountLoggedIn({ online = false } = {}) {
  localStorage.setItem('medicalfield.session', JSON.stringify(session));
  localStorage.setItem('medicalfield.simulatedOnline', String(online));
  return mount();
}

const sidebar = () => within(screen.getByRole('navigation', { name: 'Navegação principal' }));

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
    expect(screen.getByLabelText(/Simular conectividade/)).toBeTruthy();
  });

  it('com a sessão guardada abre direto (recarregar offline) e grava offline na fila', async () => {
    mountLoggedIn();

    expect(screen.getByRole('button', { name: /Bruno Lima/ })).toBeTruthy();
    expect(screen.getByTestId('connectivity').textContent).toContain('Offline');
    fireEvent.click(sidebar().getByRole('button', { name: 'Criar pessoa' }));
    fireEvent.change(screen.getByLabelText('Nome'), { target: { value: 'Maria' } });
    fireEvent.click(screen.getByRole('button', { name: 'Salvar pessoa' }));

    expect(await screen.findByText(/salva no dispositivo/)).toBeTruthy();
    await waitFor(() => expect(screen.getByTestId('pending').textContent).toContain('Pendentes: 1'));
    expect(sidebar().getByText('1')).toBeTruthy(); // contador no item da fila
    expect(await db.outbox.count()).toBe(1);
    expect(fetch).not.toHaveBeenCalled();
  });

  it('a chave "Simular conectividade" muda o indicador', () => {
    mountLoggedIn({ online: true });
    expect(screen.getByTestId('connectivity').textContent).toContain('Online');
    fireEvent.click(screen.getByLabelText(/Simular conectividade/));
    expect(screen.getByTestId('connectivity').textContent).toContain('Offline');
  });

  it('abre em "Registrar atendimento"; trocar o protocolo troca as cores da triagem', async () => {
    mountLoggedIn();
    expect(sidebar().getByRole('button', { name: 'Registrar atendimento' }).getAttribute('aria-current')).toBe('page');
    expect(screen.getByRole('radio', { name: 'Laranja' })).toBeTruthy();
    expect(screen.queryByRole('radio', { name: 'Preto' })).toBeNull();

    fireEvent.change(screen.getByLabelText('Protocolo de triagem'), { target: { value: 'start' } });
    expect(screen.getByRole('radio', { name: 'Preto' })).toBeTruthy();
    expect(screen.queryByRole('radio', { name: 'Laranja' })).toBeNull();
    expect((screen.getByRole('radio', { name: 'Verde' }) as HTMLInputElement).checked).toBe(true);
  });

  it('mostra o total do Glasgow com as três respostas', () => {
    mountLoggedIn();
    fireEvent.change(screen.getByLabelText('Ocular'), { target: { value: '4' } });
    fireEvent.change(screen.getByLabelText('Verbal'), { target: { value: '5' } });
    expect(screen.queryByText('Total: 15')).toBeNull();
    fireEvent.change(screen.getByLabelText('Motora'), { target: { value: '6' } });
    expect(screen.getByText('Total: 15')).toBeTruthy();
  });

  it('temperatura fora da faixa: mostra o erro no campo e não entra na fila', async () => {
    await db.patients.add({ id: 'p9', name: 'Juliana Alves' });
    mountLoggedIn();
    await screen.findByRole('option', { name: 'Juliana Alves' });
    fireEvent.change(screen.getByLabelText('Pessoa'), { target: { value: 'p9' } });
    fireEvent.change(screen.getByLabelText('Queixa principal'), { target: { value: 'Febre' } });
    fireEvent.change(screen.getByLabelText('Temperatura'), { target: { value: '50' } });
    fireEvent.click(screen.getByRole('button', { name: 'Salvar atendimento' }));

    expect(await screen.findByText('Deve estar entre 25 e 45.')).toBeTruthy();
    expect(screen.getByLabelText('Temperatura').getAttribute('aria-invalid')).toBe('true');
    expect(await db.outbox.count()).toBe(0);
    expect(await db.encounters.count()).toBe(0);

    // corrigido, salva
    fireEvent.change(screen.getByLabelText('Temperatura'), { target: { value: '38.5' } });
    fireEvent.click(screen.getByRole('button', { name: 'Salvar atendimento' }));
    expect(await screen.findByText('Atendimento salvo no dispositivo.')).toBeTruthy();
    expect(screen.queryByText('Deve estar entre 25 e 45.')).toBeNull();
    expect(await db.outbox.count()).toBe(1);
  });

  it('Glasgow incompleto é acusado (antes era descartado sem aviso)', async () => {
    await db.patients.add({ id: 'p9', name: 'Juliana Alves' });
    mountLoggedIn();
    await screen.findByRole('option', { name: 'Juliana Alves' });
    fireEvent.change(screen.getByLabelText('Pessoa'), { target: { value: 'p9' } });
    fireEvent.change(screen.getByLabelText('Queixa principal'), { target: { value: 'Trauma craniano' } });
    fireEvent.change(screen.getByLabelText('Ocular'), { target: { value: '3' } });
    fireEvent.change(screen.getByLabelText('Verbal'), { target: { value: '4' } });
    fireEvent.click(screen.getByRole('button', { name: 'Salvar atendimento' }));

    expect(await screen.findByText('Preencha ocular, verbal e motora juntos.')).toBeTruthy();
    expect(await db.outbox.count()).toBe(0);
  });

  it('obrigatórios em branco mostram "Obrigatório." em português', async () => {
    mountLoggedIn();
    fireEvent.click(sidebar().getByRole('button', { name: 'Criar pessoa' }));
    fireEvent.change(screen.getByLabelText('CPF'), { target: { value: '123' } });
    fireEvent.click(screen.getByRole('button', { name: 'Salvar pessoa' }));
    expect(await screen.findByText('Obrigatório.')).toBeTruthy();
    expect(screen.getByText('O CPF tem 11 dígitos.')).toBeTruthy();
    expect(await db.outbox.count()).toBe(0);
  });

  it('a fila mostra o resumo e os dados no dispositivo', async () => {
    mountLoggedIn();
    fireEvent.click(sidebar().getByRole('button', { name: 'Fila de sincronização' }));
    expect(await screen.findByText('Nada pendente: tudo foi enviado ao servidor.')).toBeTruthy();
    expect(screen.getByText('Dados no dispositivo')).toBeTruthy();
    expect(screen.getByText('0 medicamentos · 0 atendimentos')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Sincronizar agora' })).toBeTruthy();
  });

  it('"Sair" no menu do usuário volta para o login', async () => {
    mountLoggedIn({ online: true });
    await userEvent.click(screen.getByRole('button', { name: /Bruno Lima/ }));
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Sair' }));
    expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy();
    expect(localStorage.getItem('medicalfield.session')).toBeNull();
  });
});
