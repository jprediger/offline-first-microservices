import { useEffect, useState } from 'react';
import { liveQuery } from 'dexie';
import { ClipboardPlusIcon, FileHeartIcon, RefreshCwIcon, UserPlusIcon } from 'lucide-react';
import { clearSession, loadSession, type Session } from '@medicalfield/shared';
import { AppShell, LoginScreen, Toaster, cn, formatDateTime, type NavGroup } from '@medicalfield/ui';
import { Button } from '@medicalfield/ui/components/button';
import { Label } from '@medicalfield/ui/components/label';
import { Separator } from '@medicalfield/ui/components/separator';
import { Spinner } from '@medicalfield/ui/components/spinner';
import { Switch } from '@medicalfield/ui/components/switch';
import type { ClinicalFacade } from '../data/clinical-facade.ts';
import type { Connectivity, ConnectivityMonitor } from '../sync/connectivity.ts';
import type { SyncEngine, SyncStatus } from '../sync/sync-engine.ts';
import { EncounterForm, MedicalRecordForm, PatientForm, QueueScreen } from './screens.tsx';

interface Props {
  monitor: ConnectivityMonitor;
  engine: SyncEngine;
  facade: ClinicalFacade;
}

type Tab = 'atendimento' | 'pessoa' | 'prontuario' | 'fila';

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
      <>
        <LoginScreen
          appName="MedicalField"
          appSubtitle="App do socorrista"
          blockedReason={connectivity === 'offline' ? 'O login precisa de conexão. Depois de entrar, o app funciona offline.' : undefined}
          notice={sync.needsLogin ? 'Sessão expirada. Entre de novo: a fila foi mantida.' : undefined}
          onLogin={(s) => {
            setSession(s);
            engine.loggedIn();
          }}
        >
          <div className="flex justify-center">
            <ConnectivityControl monitor={monitor} connectivity={connectivity} />
          </div>
        </LoginScreen>
        <Toaster />
      </>
    );
  }

  const pending = outbox.filter((o) => o.status !== 'failed').length;
  const failed = outbox.length - pending;
  const online = connectivity === 'online';

  const nav: NavGroup[] = [
    {
      label: 'Registro',
      items: [
        { id: 'atendimento', label: 'Registrar atendimento', icon: ClipboardPlusIcon },
        { id: 'pessoa', label: 'Criar pessoa', icon: UserPlusIcon },
        { id: 'prontuario', label: 'Criar prontuário', icon: FileHeartIcon },
      ],
    },
    {
      label: 'Sincronização',
      items: [{ id: 'fila', label: 'Fila de sincronização', icon: RefreshCwIcon, badge: outbox.length }],
    },
  ];

  return (
    <>
      <AppShell
        appName="MedicalField"
        appSubtitle="App do socorrista"
        nav={nav}
        activeId={tab}
        onNavigate={(id) => setTab(id as Tab)}
        user={session.professional}
        onLogout={() => {
          clearSession();
          setSession(null);
        }}
        headerActions={
          <>
            <ConnectivityControl monitor={monitor} connectivity={connectivity} />
            <Button
              variant="ghost"
              size="icon"
              aria-label="Sincronizar"
              title={online ? 'Sincronizar' : 'Sem conexão: a fila espera'}
              disabled={!online || sync.running}
              onClick={() => void engine.requestSync()}
            >
              {sync.running ? <Spinner aria-hidden /> : <RefreshCwIcon />}
            </Button>
          </>
        }
        sidebarFooter={<SyncSummary pending={pending} failed={failed} sync={sync} />}
      >
        {tab === 'pessoa' && <PatientForm facade={facade} />}
        {tab === 'prontuario' && <MedicalRecordForm facade={facade} />}
        {tab === 'atendimento' && <EncounterForm facade={facade} />}
        {tab === 'fila' && <QueueScreen facade={facade} engine={engine} sync={sync} />}
      </AppShell>
      <Toaster />
    </>
  );
}

function ConnectivityControl({ monitor, connectivity }: { monitor: ConnectivityMonitor; connectivity: Connectivity }) {
  const online = connectivity === 'online';
  // Estado próprio: com a rede real fora, mudar a chave não muda a conectividade (nem rerrenderiza).
  const [simulated, setSimulated] = useState(monitor.simulatedOnline);
  return (
    <div
      className={cn(
        'flex h-8 items-center gap-2 rounded-lg border px-2 text-sm',
        online ? 'border-success/30 bg-success/10' : 'border-destructive/30 bg-destructive/10',
      )}
    >
      <span data-testid="connectivity" className={cn('flex items-center gap-1.5 font-medium', online ? 'text-success' : 'text-destructive')}>
        <span className="relative flex size-2">
          {online && <span className="absolute inline-flex size-full animate-ping rounded-full bg-success opacity-60" />}
          <span className={cn('relative inline-flex size-2 rounded-full', online ? 'bg-success' : 'bg-destructive')} />
        </span>
        {online ? 'Online' : 'Offline'}
      </span>
      <Separator orientation="vertical" className="data-[orientation=vertical]:h-4" />
      <Switch
        id="simulated-online"
        size="sm"
        checked={simulated}
        onCheckedChange={(checked) => {
          monitor.setSimulatedOnline(checked);
          setSimulated(checked);
        }}
      />
      {/* Visível de sm para cima: o enunciado pede a chave nomeada no roteiro em sala (projetor ou zoom do SO). */}
      <Label htmlFor="simulated-online" className="sr-only text-xs font-normal sm:not-sr-only">
        Simular conectividade
      </Label>
    </div>
  );
}

function SyncSummary({ pending, failed, sync }: { pending: number; failed: number; sync: SyncStatus }) {
  return (
    <div className="space-y-1 rounded-lg border bg-background p-3 text-xs group-data-[collapsible=icon]:hidden">
      <p data-testid="pending" className="flex items-center gap-1.5 text-sm">
        Pendentes: <strong className="tabular-nums">{pending}</strong>
        {failed > 0 && (
          <>
            {' '}· Falhos: <strong className="text-destructive tabular-nums">{failed}</strong>
          </>
        )}
        {sync.running && <Spinner className="ml-auto size-3.5" aria-label="Sincronizando" />}
      </p>
      <p className="text-muted-foreground">Último sync: {sync.lastSyncAt ? formatDateTime(sync.lastSyncAt) : 'nunca'}</p>
    </div>
  );
}
