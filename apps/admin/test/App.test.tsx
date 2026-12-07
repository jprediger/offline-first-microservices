import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { App } from '../src/App.tsx';

const professional = { id: 'p1', registration: 'RES0001', registration_type: 'rescuer', name: 'Bruno Lima', role: 'rescuer' };
const encounter = {
  id: 'e1', patient_id: 'p9', patient_name: 'Marcos Pereira', professional_id: 'RES0001',
  started_at: '2026-12-01T17:05:00Z', recorded_at: '2026-12-01T17:07:00Z', chief_complaint: 'Dor torácica',
  triage_protocol: 'manchester', triage_color: 'orange', location: 'BR-386', assessments: [], medication_administrations: [],
};

type Call = { method: string; url: string; body: any };
let calls: Call[];
let routes: Record<string, () => Response>;

beforeEach(() => {
  localStorage.clear();
  calls = [];
  routes = {
    'POST /auth/login': () => Response.json({ access_token: 'jwt', token_type: 'Bearer', expires_in: 3600, professional }),
    'GET /atendimento': () => Response.json([encounter]),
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
});

async function loginAs() {
  render(<App />);
  fireEvent.change(screen.getByLabelText(/Registro/), { target: { value: 'RES0001' } });
  fireEvent.change(screen.getByLabelText(/Senha/), { target: { value: 'segredo' } });
  fireEvent.click(screen.getByRole('button', { name: 'Entrar' }));
  await screen.findByText(/Bruno Lima/);
}

describe('portal', () => {
  it('login leva aos atendimentos (passos 1 e 4)', async () => {
    await loginAs();
    expect(calls[0]).toMatchObject({ method: 'POST', url: '/auth/login', body: { registration: 'RES0001', password: 'segredo' } });
    expect(await screen.findByText('Marcos Pereira')).toBeTruthy();
    expect(location.pathname).toBe('/dashboard/atendimentos');
  });

  it('login recusado mostra o erro', async () => {
    routes['POST /auth/login'] = () => Response.json({ error: 'invalid credentials' }, { status: 401 });
    render(<App />);
    fireEvent.change(screen.getByLabelText(/Registro/), { target: { value: 'X' } });
    fireEvent.change(screen.getByLabelText(/Senha/), { target: { value: 'y' } });
    fireEvent.click(screen.getByRole('button', { name: 'Entrar' }));
    expect(await screen.findByText(/inválidos/)).toBeTruthy();
  });

  it.each([
    ['Medicamentos', '/medicamento', 'Comprimido 100 mg'],
    ['Profissionais', '/profissional', 'b@x'],
    ['Prontuários', '/prontuario', 'dipirona'],
  ])('lista %s (passos 2 e 3)', async (link, url, text) => {
    await loginAs();
    fireEvent.click(screen.getByRole('link', { name: link }));
    expect(await screen.findByText(text)).toBeTruthy();
    expect(calls.some((c) => c.url === url)).toBe(true);
  });

  it('baixa a ficha em PDF e envia por e-mail (passos 16 e 17)', async () => {
    await loginAs();
    fireEvent.click(await screen.findByRole('button', { name: 'PDF' }));
    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled());
    expect(calls.some((c) => c.url === '/ficha/e1/pdf')).toBe(true);

    vi.spyOn(window, 'prompt').mockReturnValue('');
    fireEvent.click(screen.getByRole('button', { name: 'E-mail' }));
    expect(await screen.findByText(/Ficha enviada para marcos@example.com/)).toBeTruthy();
    expect(calls.find((c) => c.url === '/ficha/e1/email')!.body).toEqual({});
  });

  it('mostra a auditoria com filtro por serviço', async () => {
    await loginAs();
    fireEvent.click(screen.getByRole('link', { name: 'Auditoria' }));
    expect(await screen.findByText('req-7')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Serviço'), { target: { value: 'clinical' } });
    await waitFor(() => expect(calls.some((c) => c.url.startsWith('/log?') && c.url.includes('service=clinical'))).toBe(true));
  });

  it('token recusado (401) volta para o login', async () => {
    routes['GET /atendimento'] = () => Response.json({ error: 'unauthorized' }, { status: 401 });
    await loginAs();
    expect(await screen.findByRole('button', { name: 'Entrar' })).toBeTruthy();
    expect(localStorage.getItem('medicalfield.session')).toBeNull();
  });
});
