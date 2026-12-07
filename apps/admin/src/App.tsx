import { useEffect, useState } from 'react';
import { ClipboardListIcon, FileHeartIcon, PillIcon, ShieldCheckIcon, UsersIcon } from 'lucide-react';
import { HttpError, clearSession, loadSession, type Session } from '@medicalfield/shared';
import { AppShell, LoginScreen, Toaster, type NavGroup } from '@medicalfield/ui';
import { AuditPage, EncountersPage, MedicalRecordsPage, MedicationsPage, ProfessionalsPage, type PageProps } from './pages.tsx';

// Rotas de UI do portal ficam sob /dashboard/... para não colidir com as rotas da API no gateway.
const PAGES = [
  { id: 'atendimentos', label: 'Atendimentos', icon: ClipboardListIcon, group: 'Clínico', Page: EncountersPage },
  { id: 'prontuarios', label: 'Prontuários', icon: FileHeartIcon, group: 'Clínico', Page: MedicalRecordsPage },
  { id: 'medicamentos', label: 'Medicamentos', icon: PillIcon, group: 'Clínico', Page: MedicationsPage },
  { id: 'profissionais', label: 'Profissionais', icon: UsersIcon, group: 'Administração', Page: ProfessionalsPage },
  { id: 'auditoria', label: 'Auditoria', icon: ShieldCheckIcon, group: 'Administração', Page: AuditPage },
].map((p) => ({ ...p, path: `/dashboard/${p.id}` }));

const NAV: NavGroup[] = ['Clínico', 'Administração'].map((label) => ({
  label,
  items: PAGES.filter((p) => p.group === label).map(({ id, label, icon, path }) => ({ id, label, icon, href: path })),
}));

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

  if (!session) {
    return (
      <>
        <LoginScreen appName="MedicalField" appSubtitle="Portal de gestão" onLogin={setSession} />
        <Toaster />
      </>
    );
  }

  const current = page ?? PAGES[0];
  const logout = () => {
    clearSession();
    setSession(null);
  };
  const onError: PageProps['onError'] = (err) => {
    if (err instanceof HttpError && err.status === 401) {
      logout();
      return 'Sessão expirada.';
    }
    return err instanceof HttpError ? err.message : 'Sem conexão com o servidor.';
  };

  return (
    <>
      <AppShell
        appName="MedicalField"
        appSubtitle="Portal de gestão"
        nav={NAV}
        activeId={current.id}
        onNavigate={(id) => navigate(`/dashboard/${id}`)}
        user={session.professional}
        onLogout={logout}
      >
        <current.Page key={current.id} token={session.token} onError={onError} />
      </AppShell>
      <Toaster />
    </>
  );
}
