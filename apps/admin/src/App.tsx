import { useEffect, useState, type FormEvent } from 'react';
import { HttpError, clearSession, loadSession, login, type Session } from '@medicalfield/shared';
import { AuditPage, EncountersPage, MedicalRecordsPage, MedicationsPage, ProfessionalsPage } from './pages.tsx';

// Rotas de UI do portal ficam sob /dashboard/... para não colidir com as rotas da API no gateway.
const PAGES = [
  { path: '/dashboard/atendimentos', label: 'Atendimentos', Page: EncountersPage },
  { path: '/dashboard/prontuarios', label: 'Prontuários', Page: MedicalRecordsPage },
  { path: '/dashboard/medicamentos', label: 'Medicamentos', Page: MedicationsPage },
  { path: '/dashboard/profissionais', label: 'Profissionais', Page: ProfessionalsPage },
  { path: '/dashboard/auditoria', label: 'Auditoria', Page: AuditPage },
];

export interface PageProps {
  token: string;
  /** Repassa o erro da API: 401 encerra a sessão; o resto vira mensagem na tela. */
  onError: (err: unknown) => string;
}

/** Roteador mínimo: o caminho vem do location e muda por history.pushState. */
function usePath(): [string, (path: string) => void] {
  const [path, setPath] = useState(location.pathname);
  useEffect(() => {
    const onPop = () => setPath(location.pathname);
    window.addEventListener('popstate', onPop);
    return () => window.removeEventListener('popstate', onPop);
  }, []);
  const navigate = (to: string) => {
    history.pushState(null, '', to);
    setPath(to);
  };
  return [path, navigate];
}

export function App() {
  const [session, setSession] = useState<Session | null>(loadSession);
  const [path, navigate] = usePath();
  const page = PAGES.find((p) => p.path === path);

  useEffect(() => {
    if (session && !page) history.replaceState(null, '', PAGES[0].path);
  }, [session, page]);

  if (!session) return <LoginScreen onLogin={setSession} />;

  const { Page } = page ?? PAGES[0];
  const logout = () => {
    clearSession();
    setSession(null);
  };
  const onError = (err: unknown) => {
    if (err instanceof HttpError && err.status === 401) {
      logout();
      return 'Sessão expirada.';
    }
    return err instanceof HttpError ? err.message : 'Sem conexão com o servidor.';
  };

  return (
    <main style={styles.main}>
      <header style={styles.header}>
        <h1 style={{ margin: 0 }}>MedicalField · Portal</h1>
        <span>
          {session.professional.name} ({session.professional.registration}){' '}
          <button onClick={logout}>Sair</button>
        </span>
      </header>
      <nav style={styles.nav}>
        {PAGES.map((p) => (
          <a
            key={p.path}
            href={p.path}
            style={{ fontWeight: (page ?? PAGES[0]) === p ? 'bold' : 'normal' }}
            onClick={(e) => {
              e.preventDefault();
              navigate(p.path);
            }}
          >
            {p.label}
          </a>
        ))}
      </nav>
      <Page key={path} token={session.token} onError={onError} />
    </main>
  );
}

function LoginScreen({ onLogin }: { onLogin: (s: Session) => void }) {
  const [registration, setRegistration] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    try {
      onLogin(await login(registration.trim(), password));
    } catch (err) {
      if (!(err instanceof HttpError)) setError('Sem conexão com o servidor.');
      else setError(err.status === 401 ? 'Registro ou senha inválidos.' : err.message);
    }
  }

  return (
    <main style={styles.main}>
      <h1>MedicalField · Portal</h1>
      <form onSubmit={submit} style={{ display: 'grid', gap: '0.75rem', maxWidth: 320 }}>
        <label>
          Registro (CRM, COREN ou socorrista)
          <input value={registration} onChange={(e) => setRegistration(e.target.value)} required style={styles.input} />
        </label>
        <label>
          Senha
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required style={styles.input} />
        </label>
        {error && <p style={{ color: '#b91c1c' }}>{error}</p>}
        <button type="submit">Entrar</button>
      </form>
    </main>
  );
}

export const styles = {
  main: { fontFamily: 'system-ui, sans-serif', padding: '1.5rem 2rem' },
  header: { display: 'flex', justifyContent: 'space-between', alignItems: 'center' },
  nav: { display: 'flex', gap: '1.25rem', margin: '1rem 0 1.5rem' },
  input: { display: 'block', width: '100%' },
  table: { borderCollapse: 'collapse', width: '100%', fontSize: 14 },
  cell: { borderBottom: '1px solid #e5e7eb', padding: '0.4rem 0.5rem', textAlign: 'left', verticalAlign: 'top' },
} satisfies Record<string, React.CSSProperties>;
