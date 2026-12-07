import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ClipboardListIcon, PillIcon, ShieldCheckIcon } from 'lucide-react';
import { AppShell, type NavGroup } from '../src/index.ts';

const nav: NavGroup[] = [
  {
    label: 'Clínico',
    items: [
      { id: 'atendimentos', label: 'Atendimentos', icon: ClipboardListIcon, href: '/dashboard/atendimentos' },
      { id: 'medicamentos', label: 'Medicamentos', icon: PillIcon, href: '/dashboard/medicamentos', badge: 3 },
    ],
  },
  { label: 'Administração', items: [{ id: 'auditoria', label: 'Auditoria', icon: ShieldCheckIcon }] },
];
const user = { name: 'Bruno Lima', registration: 'RES0001', role: 'rescuer' as const };

function renderShell(props: Partial<React.ComponentProps<typeof AppShell>> = {}) {
  const onNavigate = vi.fn();
  const onLogout = vi.fn();
  render(
    <AppShell
      appName="MedicalField"
      appSubtitle="Portal"
      nav={nav}
      activeId="medicamentos"
      onNavigate={onNavigate}
      user={user}
      onLogout={onLogout}
      {...props}
    >
      <p>conteúdo da tela</p>
    </AppShell>,
  );
  return { onNavigate, onLogout };
}

afterEach(() => {
  cleanup();
  document.cookie = 'sidebar_state=; path=/; max-age=0';
});

// A trilha do cabeçalho repete o grupo e a tela (e o BreadcrumbPage tem role="link"):
// as consultas da navegação ficam restritas à sidebar.
const sidebar = () => within(screen.getByRole('navigation', { name: 'Navegação principal' }));

describe('AppShell', () => {
  it('mostra a marca, os grupos da navegação e o conteúdo', () => {
    renderShell();
    expect(screen.getByText('MedicalField')).toBeTruthy();
    expect(sidebar().getByText('Clínico')).toBeTruthy();
    expect(sidebar().getByText('Administração')).toBeTruthy();
    expect(screen.getByText('conteúdo da tela')).toBeTruthy();
  });

  it('item com href vira link, sem href vira botão; o ativo leva aria-current', () => {
    renderShell();
    const active = sidebar().getByRole('link', { name: /Medicamentos/ });
    expect(active.getAttribute('href')).toBe('/dashboard/medicamentos');
    expect(active.getAttribute('aria-current')).toBe('page');
    expect(sidebar().getByRole('link', { name: 'Atendimentos' }).getAttribute('aria-current')).toBeNull();
    expect(sidebar().getByRole('button', { name: 'Auditoria' })).toBeTruthy();
  });

  it('mostra o contador do item (badge)', () => {
    renderShell();
    expect(sidebar().getByText('3')).toBeTruthy();
  });

  it('clicar num item navega sem recarregar a página', async () => {
    const { onNavigate } = renderShell();
    await userEvent.click(sidebar().getByRole('link', { name: 'Atendimentos' }));
    expect(onNavigate).toHaveBeenCalledWith('atendimentos');
    await userEvent.click(sidebar().getByRole('button', { name: 'Auditoria' }));
    expect(onNavigate).toHaveBeenCalledWith('auditoria');
  });

  it('Ctrl+clique num item sem href (botão) também navega', () => {
    const { onNavigate } = renderShell();
    fireEvent.click(sidebar().getByRole('button', { name: 'Auditoria' }), { ctrlKey: true });
    expect(onNavigate).toHaveBeenCalledWith('auditoria');
  });

  it('Ctrl+clique num link fica com o navegador (abrir em outra aba)', () => {
    const { onNavigate } = renderShell();
    fireEvent.click(sidebar().getByRole('link', { name: 'Atendimentos' }), { ctrlKey: true });
    expect(onNavigate).not.toHaveBeenCalled();
  });

  it('a marca no topo da sidebar não é um botão', () => {
    renderShell();
    expect(screen.queryByRole('button', { name: /MedicalField/ })).toBeNull();
  });

  it('lembra a sidebar recolhida ao recarregar', async () => {
    renderShell();
    // O gatilho do cabeçalho (a borda da sidebar, SidebarRail, tem o mesmo nome).
    await userEvent.click(document.querySelector<HTMLElement>('[data-sidebar="trigger"]')!);
    expect(document.querySelector('[data-slot="sidebar"][data-state="collapsed"]')).toBeTruthy();
    cleanup();
    renderShell();
    expect(document.querySelector('[data-slot="sidebar"][data-state="collapsed"]')).toBeTruthy();
  });

  it('o cabeçalho mostra a trilha grupo › tela ativa e as ações extras', () => {
    renderShell({ headerActions: <button>Sincronizar</button> });
    const trail = screen.getByRole('navigation', { name: 'Trilha de navegação' });
    expect(within(trail).getByText('Clínico')).toBeTruthy();
    expect(within(trail).getByText('Medicamentos')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Sincronizar' })).toBeTruthy();
  });

  it('o menu do usuário mostra registro e papel, e "Sair" encerra a sessão', async () => {
    const { onLogout } = renderShell();
    await userEvent.click(screen.getByRole('button', { name: /Bruno Lima/ }));
    const menu = await screen.findByRole('menu');
    expect(within(menu).getByText(/RES0001/)).toBeTruthy();
    expect(within(menu).getByText(/Socorrista/)).toBeTruthy();
    await userEvent.click(within(menu).getByRole('menuitem', { name: 'Sair' }));
    expect(onLogout).toHaveBeenCalled();
  });
});
