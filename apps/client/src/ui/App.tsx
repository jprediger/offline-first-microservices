import { useEffect, useState, type FormEvent } from 'react';
import { liveQuery } from 'dexie';
import { HttpError, clearSession, loadSession, login, type Session } from '@medicalfield/shared';
import type { ClinicalFacade } from '../data/clinical-facade.ts';
import type { Connectivity, ConnectivityMonitor } from '../sync/connectivity.ts';
import type { SyncEngine, SyncStatus } from '../sync/sync-engine.ts';
import { EncounterForm, MedicalRecordForm, PatientForm, QueueScreen } from './screens.tsx';

interface Props {
  monitor: ConnectivityMonitor;
  engine: SyncEngine;
  facade: ClinicalFacade;
}

type Tab = 'pessoa' | 'prontuario' | 'atendimento' | 'fila';
const TABS: [Tab, string][] = [
  ['pessoa', 'Criar pessoa'],
  ['prontuario', 'Criar prontuário'],
  ['atendimento', 'Registrar atendimento'],
  ['fila', 'Fila de sincronização'],
];

/** Lê do Dexie e rerrenderiza quando os dados mudam (liveQuery). */
export function useLive<T>(query: () => Promise<T>, initial: T): T {
  const [value, setValue] = useState(initial);
  useEffect(() => {
    const sub = liveQuery(query).subscribe({ next: setValue, error: console.error });
    return () => sub.unsubscribe();
  }, []); // eslint-disable-line react-hooks/exhaustive-deps
  return value;
}

export function useConnectivity(monitor: ConnectivityMonitor): Connectivity {
  const [state, setState] = useState(monitor.state);
  useEffect(() => monitor.subscribe(setState), [monitor]);
  return state;
}

export function useSyncStatus(engine: SyncEngine): SyncStatus {
  const [status, setStatus] = useState(engine.status);
  useEffect(() => engine.subscribe(setStatus), [engine]);
  return status;
}

export function App({ monitor, engine, facade }: Props) {
  const [session, setSession] = useState<Session | null>(loadSession);
  const [tab, setTab] = useState<Tab>('atendimento');
  const connectivity = useConnectivity(monitor);
  const sync = useSyncStatus(engine);
  const outbox = useLive(facade.outbox, []);

  // 401 no sync: o engine já limpou a sessão; volta para a tela de login.
  useEffect(() => {
    if (sync.needsLogin) setSession(null);
  }, [sync.needsLogin]);

  if (!session) {
    return (
      <Shell>
        <ConnectivityBar monitor={monitor} connectivity={connectivity} />
        {sync.needsLogin && <p style={styles.warn}>Sessão expirada. Entre de novo: a fila foi mantida.</p>}
        <LoginScreen
          offline={connectivity === 'offline'}
          onLogin={(s) => {
            setSession(s);
            engine.loggedIn();
          }}
        />
      </Shell>
    );
  }

  const pending = outbox.filter((o) => o.status !== 'failed').length;
  const failed = outbox.length - pending;

  return (
    <Shell>
      <header style={styles.header}>
        <span>
          {session.professional.name} ({session.professional.registration})
        </span>
        <button
          onClick={() => {
            clearSession();
            setSession(null);
          }}
        >
          Sair
        </button>
      </header>
      <ConnectivityBar monitor={monitor} connectivity={connectivity} />
      <p>
        Pendentes: <strong>{pending}</strong>
        {failed > 0 && (
          <>
            {' '}· Falhos: <strong style={{ color: '#b91c1c' }}>{failed}</strong>
          </>
        )}
        {sync.running && ' · sincronizando...'}
      </p>
      <nav style={styles.tabs}>
        {TABS.map(([id, label]) => (
          <button key={id} onClick={() => setTab(id)} disabled={tab === id}>
            {label}
          </button>
        ))}
      </nav>
      {tab === 'pessoa' && <PatientForm facade={facade} />}
      {tab === 'prontuario' && <MedicalRecordForm facade={facade} />}
      {tab === 'atendimento' && <EncounterForm facade={facade} />}
      {tab === 'fila' && <QueueScreen facade={facade} engine={engine} sync={sync} />}
    </Shell>
  );
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    <main style={{ fontFamily: 'system-ui, sans-serif', padding: '1rem', maxWidth: 720, margin: '0 auto' }}>
      <h1 style={{ color: '#b91c1c' }}>MedicalField · Socorrista</h1>
      {children}
    </main>
  );
}

function ConnectivityBar({ monitor, connectivity }: { monitor: ConnectivityMonitor; connectivity: Connectivity }) {
  const online = connectivity === 'online';
  // Estado próprio: com a rede real fora, mudar a chave não muda a conectividade (nem rerrenderiza).
  const [simulated, setSimulated] = useState(monitor.simulatedOnline);
  return (
    <div style={{ ...styles.bar, background: online ? '#dcfce7' : '#fee2e2' }}>
      <strong data-testid="connectivity">{online ? '● Online' : '● Offline'}</strong>
      <label>
        <input
          type="checkbox"
          checked={simulated}
          onChange={(e) => {
            monitor.setSimulatedOnline(e.target.checked);
            setSimulated(e.target.checked);
          }}
        />{' '}
        Simular conectividade
      </label>
    </div>
  );
}

function LoginScreen({ offline, onLogin }: { offline: boolean; onLogin: (s: Session) => void }) {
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
    <form onSubmit={submit} style={styles.form}>
      <h2>Entrar</h2>
      <label>
        Registro (CRM, COREN ou socorrista)
        <input value={registration} onChange={(e) => setRegistration(e.target.value)} required />
      </label>
      <label>
        Senha
        <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required />
      </label>
      {offline && <p style={styles.warn}>O login precisa de conexão. Depois de entrar, o app funciona offline.</p>}
      {error && <p style={styles.warn}>{error}</p>}
      <button type="submit" disabled={offline}>
        Entrar
      </button>
    </form>
  );
}

export const styles = {
  header: { display: 'flex', justifyContent: 'space-between', alignItems: 'center' },
  bar: { display: 'flex', justifyContent: 'space-between', padding: '0.5rem 0.75rem', borderRadius: 6 },
  tabs: { display: 'flex', gap: '0.5rem', flexWrap: 'wrap', margin: '1rem 0' },
  form: { display: 'grid', gap: '0.75rem', maxWidth: 520 },
  warn: { color: '#b91c1c' },
  table: { borderCollapse: 'collapse', width: '100%' },
} satisfies Record<string, React.CSSProperties>;
