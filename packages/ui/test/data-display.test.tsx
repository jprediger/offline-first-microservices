import { afterEach, describe, expect, it } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';
import { DataTable, PageHeader, StatCard, TriageBadge } from '../src/index.ts';

afterEach(cleanup);

type Row = { name: string; dose: number };
const columns = [
  { header: 'Nome', cell: (r: Row) => r.name },
  { header: 'Dose', cell: (r: Row) => `${r.dose} mg`, className: 'text-right' },
];

describe('DataTable', () => {
  it('sem dados ainda (null) mostra o estado de carregando', () => {
    render(<DataTable rows={null} columns={columns} empty="Nada aqui." />);
    expect(screen.getByRole('status').textContent).toContain('Carregando');
    expect(screen.queryByText('Nada aqui.')).toBeNull();
  });

  it('falha ao carregar: sai do estado de carregando e avisa', () => {
    render(<DataTable rows={null} columns={columns} empty="Nada aqui." failed />);
    expect(screen.queryByRole('status')).toBeNull();
    expect(screen.getByText('Não foi possível carregar os dados.')).toBeTruthy();
  });

  it('lista vazia mostra a mensagem de vazio', () => {
    render(<DataTable rows={[]} columns={columns} empty="Nada aqui." />);
    expect(screen.getByText('Nada aqui.')).toBeTruthy();
    expect(screen.queryByRole('table')).toBeNull();
  });

  it('mostra cabeçalhos e uma linha por item', () => {
    render(<DataTable rows={[{ name: 'AAS', dose: 100 }, { name: 'Dipirona', dose: 500 }]} columns={columns} empty="-" />);
    expect(screen.getByRole('columnheader', { name: 'Nome' })).toBeTruthy();
    expect(screen.getAllByRole('row')).toHaveLength(3);
    expect(screen.getByRole('cell', { name: '500 mg' })).toBeTruthy();
  });
});

describe('TriageBadge', () => {
  it.each([
    ['orange', 'Laranja'],
    ['red', 'Vermelho'],
    ['black', 'Preto'],
  ] as const)('%s vira "%s"', (color, label) => {
    render(<TriageBadge color={color} />);
    expect(screen.getByText(label)).toBeTruthy();
  });

  it('com o protocolo, mostra os dois', () => {
    render(<TriageBadge color="yellow" protocol="start" />);
    expect(screen.getByText('START · Amarelo')).toBeTruthy();
  });
});

describe('PageHeader e StatCard', () => {
  it('PageHeader mostra título, descrição e ações', () => {
    render(<PageHeader title="Medicamentos" description="Catálogo" actions={<button>Atualizar</button>} />);
    expect(screen.getByRole('heading', { name: 'Medicamentos' })).toBeTruthy();
    expect(screen.getByText('Catálogo')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Atualizar' })).toBeTruthy();
  });

  it('StatCard mostra rótulo, valor e dica', () => {
    render(<StatCard label="Pendentes" value={4} hint="na fila" />);
    expect(screen.getByText('Pendentes')).toBeTruthy();
    expect(screen.getByText('4')).toBeTruthy();
    expect(screen.getByText('na fila')).toBeTruthy();
  });
});
