import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { toast } from '@medicalfield/ui';
import { App } from '../src/App.tsx';

const professional = { id: 'p1', registration: 'RES0001', registration_type: 'rescuer', name: 'Bruno Lima', role: 'rescuer' };
const encounter = {
  id: 'e1', patient_id: 'p9', patient_name: 'Marcos Pereira', professional_id: 'RES0001',
  started_at: '2026-12-01T17:05:00Z', recorded_at: '2026-12-01T17:07:00Z', chief_complaint: 'Dor torácica',
  triage_protocol: 'manchester', triage_color: 'orange', location: 'BR-386', assessments: [], medication_administrations: [],
};
const otherEncounter = { ...encounter, id: 'e2', patient_name: 'Ana Souza', chief_complaint: 'Fratura de fêmur', triage_color: 'green' };

type Call = { method: string; url: string; body: any };
let calls: Call[];
let routes: Record<string, () => Response>;

beforeEach(() => {
  localStorage.clear();
  calls = [];
  routes = {
    'POST /auth/login': () => Response.json({ access_token: 'jwt', token_type: 'Bearer', expires_in: 3600, professional }),
    'GET /atendimento': () => Response.json([encounter, otherEncounter]),
    'GET /medicamento': () => Response.json([{ id: 'm1', name: 'AAS', active_ingredient: 'ácido acetilsalicílico', presentation: 'Comprimido 100 mg', default_route: 'oral' }]),
    'GET /profissional': () => Response.json([{ ...professional, email: 'b@x', active: true }]),
    'GET /prontuario': () => Response.json([{ id: 'r1', patient_id: 'p9', blood_type: 'O+', allergies: ['dipirona'], comorbidities: [], continuous_medications: [], patient: { id: 'p9', name: 'Marcos Pereira', birth_date: '1971-03-14', estimated_age: null, sex: 'male' } }]),
    'GET /ficha/e1/pdf': () => new Response('%PDF', { headers: { 'Content-Type': 'application/pdf' } }),
    'POST /ficha/e1/email': () => Response.json({ status: 'sent', to: 'marcos@example.com' }),
    'GET /log': () => Response.json({ items: [{ id: 7, timestamp: '2026-12-07T13:00:00Z', service: 'clinical', source: 'server', ip: '10.0.0.1', professional_id: 'RES0001', method: 'GET', route: '/atendimento', status: 200, duration_ms: 12, request_id: 'req-7', received_at: '2026-12-07T13:00:00Z' }], limit: 50, offset: 0 }),
  };
  vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit = {}) => {
    const method = init.method ?? 'GET';
    calls.push({ method, url, body: init.body ? JSON.parse(init.body as string) : undefined });
    const handler = routes[`${method} ${url.split('?')[0]}`];
    return handler ? handler() : Response.json({ error: 'not found' }, { status: 404 });
  }));
  URL.createObjectURL = vi.fn(() => 'blob:x');
  URL.revokeObjectURL = vi.fn();
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  history.replaceState(null, '', '/');
  toast.dismiss(); // o estado dos toasts do sonner é global: não vaza para o próximo teste
});

const sidebar = () => within(screen.getByRole('navigation', { name: 'Navegação principal' }));

async function loginAs() {
  render(<App />);
  fireEvent.change(screen.getByLabelText(/Registro/), { target: { value: 'RES0001' } });
  fireEvent.change(screen.getByLabelText('Senha'), { target: { value: 'segredo' } });
  fireEvent.click(screen.getByRole('button', { name: 'Entrar' }));
  await screen.findByRole('button', { name: /Bruno Lima/ });
}

describe('portal', () => {
  it('login leva aos atendimentos, com a cor da triagem (passos 1 e 4)', async () => {
    await loginAs();
    expect(calls[0]).toMatchObject({ method: 'POST', url: '/auth/login', body: { registration: 'RES0001', password: 'segredo' } });
    expect(await screen.findByText('Marcos Pereira')).toBeTruthy();
    expect(screen.getByText('Manchester · Laranja')).toBeTruthy();
    expect(location.pathname).toBe('/dashboard/atendimentos');
  });

  it('login recusado mostra o erro', async () => {
    routes['POST /auth/login'] = () => Response.json({ error: 'invalid credentials' }, { status: 401 });
    render(<App />);
    fireEvent.change(screen.getByLabelText(/Registro/), { target: { value: 'X' } });
    fireEvent.change(screen.getByLabelText('Senha'), { target: { value: 'y' } });
    fireEvent.click(screen.getByRole('button', { name: 'Entrar' }));
    expect(await screen.findByText(/inválidos/)).toBeTruthy();
  });

  it('a sidebar agrupa as telas e a URL acompanha a navegação', async () => {
    await loginAs();
    expect(sidebar().getByText('Clínico')).toBeTruthy();
    expect(sidebar().getByText('Administração')).toBeTruthy();
    fireEvent.click(sidebar().getByRole('link', { name: 'Auditoria' }));
    expect(location.pathname).toBe('/dashboard/auditoria');
    expect(sidebar().getByRole('link', { name: 'Auditoria' }).getAttribute('aria-current')).toBe('page');
  });

  it.each([
    ['Medicamentos', '/medicamento', 'Comprimido 100 mg'],
    ['Profissionais', '/profissional', 'b@x'],
    ['Prontuários', '/prontuario', 'dipirona'],
  ])('lista %s (passos 2 e 3)', async (link, url, text) => {
    await loginAs();
    fireEvent.click(sidebar().getByRole('link', { name: link }));
    expect(await screen.findByText(text)).toBeTruthy();
    expect(calls.some((c) => c.url === url)).toBe(true);
  });

  it('mostra via e papel em português', async () => {
    await loginAs();
    fireEvent.click(sidebar().getByRole('link', { name: 'Medicamentos' }));
    expect(await screen.findByText('Oral')).toBeTruthy();
    fireEvent.click(sidebar().getByRole('link', { name: 'Profissionais' }));
    expect(await screen.findByText('Socorrista')).toBeTruthy();
  });

  it('a busca filtra os atendimentos por paciente ou queixa', async () => {
    await loginAs();
    await screen.findByText('Ana Souza');
    fireEvent.change(screen.getByRole('searchbox', { name: 'Buscar' }), { target: { value: 'fêmur' } });
    expect(screen.queryByText('Marcos Pereira')).toBeNull();
    expect(screen.getByText('Ana Souza')).toBeTruthy();
  });

  it('baixa a ficha em PDF e envia por e-mail pelo diálogo (passos 16 e 17)', async () => {
    await loginAs();
    const row = (await screen.findByText('Marcos Pereira')).closest('tr')!;
    fireEvent.click(within(row).getByRole('button', { name: 'PDF' }));
    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled());
    expect(calls.some((c) => c.url === '/ficha/e1/pdf')).toBe(true);

    await userEvent.click(within(row).getByRole('button', { name: 'E-mail' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/Marcos Pereira/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Enviar' }));
    expect(await screen.findByText(/Ficha enviada para marcos@example.com/)).toBeTruthy();
    expect(calls.find((c) => c.url === '/ficha/e1/email')!.body).toEqual({});
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  });

  it('o diálogo envia para o e-mail digitado', async () => {
    await loginAs();
    const row = (await screen.findByText('Marcos Pereira')).closest('tr')!;
    await userEvent.click(within(row).getByRole('button', { name: 'E-mail' }));
    const dialog = await screen.findByRole('dialog');
    await userEvent.type(within(dialog).getByLabelText('E-mail do destinatário'), 'hospital@example.com');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Enviar' }));
    await waitFor(() => expect(calls.find((c) => c.url === '/ficha/e1/email')?.body).toEqual({ to: 'hospital@example.com' }));
  });

  it('um envio lento não fecha o diálogo aberto depois para outro atendimento', async () => {
    let finish!: () => void;
    let delivered = false;
    const slow = new Promise<void>((resolve) => (finish = resolve));
    const original = fetch as unknown as (url: string, init?: RequestInit) => Promise<Response>;
    vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit = {}) => {
      if (url !== '/ficha/e1/email') return original(url, init);
      await slow;
      const res = await original(url, init);
      delivered = true;
      return res;
    }));

    await loginAs();
    const marcos = (await screen.findByText('Marcos Pereira')).closest('tr')!;
    await userEvent.click(within(marcos).getByRole('button', { name: 'E-mail' }));
    await userEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Enviar' }));
    await userEvent.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());

    const ana = screen.getByText('Ana Souza').closest('tr')!;
    await userEvent.click(within(ana).getByRole('button', { name: 'E-mail' }));
    expect(within(await screen.findByRole('dialog')).getByText(/Ana Souza/)).toBeTruthy();
    finish();
    await waitFor(() => expect(delivered).toBe(true));
    await new Promise((resolve) => setTimeout(resolve, 50)); // deixa o .then do envio rodar
    expect(within(screen.getByRole('dialog')).getByText(/Ana Souza/)).toBeTruthy();
  });

  it('falha ao carregar a lista mostra o erro, sem ficar carregando', async () => {
    routes['GET /medicamento'] = () => Response.json({ error: 'erro interno' }, { status: 500 });
    await loginAs();
    fireEvent.click(sidebar().getByRole('link', { name: 'Medicamentos' }));
    expect(await screen.findByText('erro interno')).toBeTruthy();
    expect(screen.getByText('Não foi possível carregar os dados.')).toBeTruthy();
  });

  it('mostra a auditoria com filtro por serviço', async () => {
    await loginAs();
    fireEvent.click(sidebar().getByRole('link', { name: 'Auditoria' }));
    expect(await screen.findByText('req-7')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Serviço'), { target: { value: 'clinical' } });
    await waitFor(() => expect(calls.some((c) => c.url.startsWith('/log?') && c.url.includes('service=clinical'))).toBe(true));
  });

  it('"Sair" no menu do usuário volta para o login', async () => {
    await loginAs();
    await userEvent.click(screen.getByRole('button', { name: /Bruno Lima/ }));
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Sair' }));
    expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy();
    expect(localStorage.getItem('medicalfield.session')).toBeNull();
  });

  it('token recusado (401) volta para o login', async () => {
    routes['GET /atendimento'] = () => Response.json({ error: 'unauthorized' }, { status: 401 });
    await loginAs();
    expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy();
    expect(localStorage.getItem('medicalfield.session')).toBeNull();
  });
});
