import { useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  AlertCircleIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  ClipboardListIcon,
  FileDownIcon,
  MailIcon,
  PillIcon,
  RefreshCwIcon,
  SearchIcon,
  SirenIcon,
} from 'lucide-react';
import {
  downloadReportPdf,
  emailReport,
  listAccessLogs,
  listEncounters,
  listMedicalRecords,
  listMedications,
  listProfessionals,
  type AccessLogFilter,
  type Encounter,
} from '@medicalfield/shared';
import {
  DataTable,
  PageHeader,
  ROLE_LABEL,
  ROUTE_LABEL,
  StatCard,
  TriageBadge,
  formatDateTime,
  toast,
} from '@medicalfield/ui';
import { Alert, AlertDescription } from '@medicalfield/ui/components/alert';
import { Badge } from '@medicalfield/ui/components/badge';
import { Button } from '@medicalfield/ui/components/button';
import { Card, CardContent } from '@medicalfield/ui/components/card';
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@medicalfield/ui/components/dialog';
import { Field, FieldDescription, FieldLabel } from '@medicalfield/ui/components/field';
import { Input } from '@medicalfield/ui/components/input';
import { NativeSelect, NativeSelectOption } from '@medicalfield/ui/components/native-select';
import { Spinner } from '@medicalfield/ui/components/spinner';

// Telas do portal. Os dados vêm direto da API (o portal é sempre online).

export interface PageProps {
  token: string;
  /** Repassa o erro da API: 401 encerra a sessão; o resto vira mensagem na tela. */
  onError: (err: unknown) => string;
}

/** Carrega uma lista da API e devolve [dados, erro, recarregar]. */
function useApi<T>(load: () => Promise<T>, onError: PageProps['onError'], deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState('');
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    setError('');
    load()
      .then((d) => alive && setData(d))
      .catch((err) => alive && setError(onError(err)));
    return () => {
      alive = false;
    };
  }, [...deps, tick]); // eslint-disable-line react-hooks/exhaustive-deps
  return [data, error, () => setTick((t) => t + 1)] as const;
}

/** Sem acento e em minúsculas, para a busca achar "femur" em "fêmur". */
const normalize = (s: string) => s.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase();

/** Filtra as linhas pelo texto digitado, comparando com os campos que `text` devolve. */
function useSearch<T>(rows: T[] | null, text: (row: T) => (string | null | undefined)[]) {
  const [query, setQuery] = useState('');
  const filtered = useMemo(() => {
    const q = normalize(query.trim());
    if (!rows || !q) return rows;
    return rows.filter((row) => text(row).some((field) => field && normalize(field).includes(q)));
  }, [rows, query]); // eslint-disable-line react-hooks/exhaustive-deps
  return [filtered, query, setQuery] as const;
}

function SearchInput({ value, onChange, placeholder }: { value: string; onChange: (v: string) => void; placeholder: string }) {
  return (
    <div className="relative w-full sm:max-w-xs">
      <SearchIcon className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
      <Input
        type="search"
        aria-label="Buscar"
        placeholder={placeholder}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="pl-8"
      />
    </div>
  );
}

function RefreshButton({ onClick }: { onClick: () => void }) {
  return (
    <Button variant="outline" onClick={onClick}>
      <RefreshCwIcon />
      Atualizar
    </Button>
  );
}

function ErrorAlert({ error }: { error: string }) {
  if (!error) return null;
  return (
    <Alert variant="destructive">
      <AlertCircleIcon />
      <AlertDescription>{error}</AlertDescription>
    </Alert>
  );
}

const count = (n: number | undefined) => (n === undefined ? '—' : n);

export function EncountersPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listEncounters(token), onError);
  const [filtered, query, setQuery] = useSearch(rows, (e) => [e.patient_name, e.chief_complaint, e.location, e.professional_id]);
  const [emailing, setEmailing] = useState<Encounter | null>(null);

  async function pdf(id: string) {
    try {
      const url = URL.createObjectURL(await downloadReportPdf(id, token));
      const a = document.createElement('a');
      a.href = url;
      a.download = `ficha-${id}.pdf`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 60_000); // revogar na hora pode cancelar o download
    } catch (err) {
      toast.error(onError(err));
    }
  }

  const highPriority = rows?.filter((e) => e.triage_color === 'red' || e.triage_color === 'orange').length;
  const medications = rows?.reduce((sum, e) => sum + e.medication_administrations.length, 0);

  return (
    <>
      <PageHeader
        title="Atendimentos"
        description="Atendimentos pré-hospitalares sincronizados pelas equipes de campo."
        actions={<RefreshButton onClick={reload} />}
      />
      <div className="grid gap-3 sm:grid-cols-3">
        <StatCard label="Atendimentos" value={count(rows?.length)} icon={ClipboardListIcon} />
        <StatCard label="Prioridade alta" value={count(highPriority)} hint="Triagem vermelha ou laranja" icon={SirenIcon} tone="destructive" />
        <StatCard label="Medicações administradas" value={count(medications)} icon={PillIcon} tone="success" />
      </div>
      <ErrorAlert error={error} />
      <SearchInput value={query} onChange={setQuery} placeholder="Paciente, queixa, local..." />
      <DataTable
        failed={Boolean(error)}
        rows={filtered}
        rowKey={(e) => e.id}
        empty={query ? 'Nenhum atendimento encontrado.' : 'Nenhum atendimento.'}
        columns={[
          { header: 'Início', cell: (e) => formatDateTime(e.started_at), className: 'whitespace-nowrap' },
          { header: 'Paciente', cell: (e) => <span className="font-medium">{e.patient_name}</span> },
          { header: 'Queixa', cell: (e) => e.chief_complaint },
          { header: 'Triagem', cell: (e) => <TriageBadge color={e.triage_color} protocol={e.triage_protocol} /> },
          { header: 'Local', cell: (e) => e.location },
          { header: 'Profissional', cell: (e) => <span className="font-mono text-xs">{e.professional_id}</span> },
          {
            header: 'Medicações',
            cell: (e) =>
              e.medication_administrations.map((m) => `${m.medication_name ?? ''} ${m.dose} ${m.dose_unit}`.trim()).join(', '),
          },
          { header: 'Recebido', cell: (e) => formatDateTime(e.received_at), className: 'whitespace-nowrap' },
          {
            header: 'Ficha',
            cell: (e) => (
              <div className="flex gap-1">
                <Button variant="outline" size="sm" onClick={() => void pdf(e.id)}>
                  <FileDownIcon />
                  PDF
                </Button>
                <Button variant="outline" size="sm" onClick={() => setEmailing(e)}>
                  <MailIcon />
                  E-mail
                </Button>
              </div>
            ),
          },
        ]}
      />
      <EmailDialog
        encounter={emailing}
        token={token}
        onError={onError}
        onClose={() => setEmailing(null)}
        // O envio pode terminar depois que o usuário fechou e abriu o diálogo de outro atendimento:
        // só fecha se o diálogo ainda for o do atendimento enviado.
        onSent={(id) => setEmailing((current) => (current?.id === id ? null : current))}
      />
    </>
  );
}

function EmailDialog({
  encounter,
  token,
  onError,
  onClose,
  onSent,
}: PageProps & { encounter: Encounter | null; onClose: () => void; onSent: (encounterId: string) => void }) {
  return (
    <Dialog open={encounter !== null} onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        {/* key: cada atendimento abre o formulário limpo */}
        {encounter && (
          <EmailForm key={encounter.id} encounter={encounter} token={token} onError={onError} onSent={() => onSent(encounter.id)} />
        )}
      </DialogContent>
    </Dialog>
  );
}

function EmailForm({ encounter, token, onError, onSent }: PageProps & { encounter: Encounter; onSent: () => void }) {
  const [to, setTo] = useState('');
  const [sending, setSending] = useState(false);

  async function send(e: FormEvent) {
    e.preventDefault();
    setSending(true);
    try {
      const sent = await emailReport(encounter.id, token, to.trim() || undefined);
      toast.success(`Ficha enviada para ${sent.to}.`);
      onSent();
    } catch (err) {
      toast.error(onError(err));
    } finally {
      setSending(false);
    }
  }

  return (
    <form onSubmit={send} className="grid gap-4">
      <DialogHeader>
        <DialogTitle>Enviar ficha por e-mail</DialogTitle>
        <DialogDescription>
          Atendimento de {encounter.patient_name ?? 'paciente'} em {formatDateTime(encounter.started_at)}.
        </DialogDescription>
      </DialogHeader>
      <Field>
        <FieldLabel htmlFor="email-to">E-mail do destinatário</FieldLabel>
        <Input id="email-to" type="email" placeholder="hospital@exemplo.com" value={to} onChange={(e) => setTo(e.target.value)} />
        <FieldDescription>Deixe em branco para enviar ao e-mail cadastrado do paciente.</FieldDescription>
      </Field>
      <DialogFooter>
        <DialogClose asChild>
          <Button type="button" variant="outline">
            Cancelar
          </Button>
        </DialogClose>
        <Button type="submit" disabled={sending}>
          {sending ? <Spinner aria-hidden /> : <MailIcon />}
          Enviar
        </Button>
      </DialogFooter>
    </form>
  );
}

const tags = (values: string[] | undefined, variant: 'outline' | 'destructive' = 'outline') =>
  values?.length ? (
    <div className="flex flex-wrap gap-1">
      {values.map((v) => (
        <Badge key={v} variant={variant}>
          {v}
        </Badge>
      ))}
    </div>
  ) : (
    <span className="text-muted-foreground">—</span>
  );

export function MedicalRecordsPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listMedicalRecords(token), onError);
  const [filtered, query, setQuery] = useSearch(rows, (r) => [r.patient?.name, ...(r.allergies ?? []), ...(r.comorbidities ?? [])]);
  return (
    <>
      <PageHeader title="Prontuários" description="Dados clínicos de base de cada paciente." actions={<RefreshButton onClick={reload} />} />
      <ErrorAlert error={error} />
      <SearchInput value={query} onChange={setQuery} placeholder="Paciente, alergia, comorbidade..." />
      <DataTable
        failed={Boolean(error)}
        rows={filtered}
        rowKey={(r) => r.id}
        empty={query ? 'Nenhum prontuário encontrado.' : 'Nenhum prontuário.'}
        columns={[
          { header: 'Paciente', cell: (r) => <span className="font-medium">{r.patient?.name}</span> },
          {
            header: 'Nascimento',
            cell: (r) => r.patient?.birth_date ?? (r.patient?.estimated_age != null ? `~${r.patient.estimated_age} anos` : ''),
          },
          { header: 'Tipo sanguíneo', cell: (r) => (r.blood_type ? <Badge variant="secondary">{r.blood_type}</Badge> : '') },
          { header: 'Alergias', cell: (r) => tags(r.allergies, 'destructive') },
          { header: 'Comorbidades', cell: (r) => tags(r.comorbidities) },
          { header: 'Uso contínuo', cell: (r) => tags(r.continuous_medications) },
          {
            header: 'Criado',
            cell: (r) => (
              <div className="whitespace-nowrap">
                {formatDateTime(r.created_at)}
                {r.created_by && <div className="font-mono text-xs text-muted-foreground">{r.created_by}</div>}
              </div>
            ),
          },
        ]}
      />
    </>
  );
}

export function MedicationsPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listMedications(token), onError);
  const [filtered, query, setQuery] = useSearch(rows, (m) => [m.name, m.active_ingredient, m.presentation]);
  return (
    <>
      <PageHeader title="Medicamentos" description="Catálogo usado nos atendimentos de campo." actions={<RefreshButton onClick={reload} />} />
      <ErrorAlert error={error} />
      <SearchInput value={query} onChange={setQuery} placeholder="Nome, princípio ativo..." />
      <DataTable
        failed={Boolean(error)}
        rows={filtered}
        rowKey={(m) => m.id}
        empty={query ? 'Nenhum medicamento encontrado.' : 'Nenhum medicamento.'}
        columns={[
          { header: 'Nome', cell: (m) => <span className="font-medium">{m.name}</span> },
          { header: 'Princípio ativo', cell: (m) => m.active_ingredient },
          { header: 'Apresentação', cell: (m) => m.presentation },
          { header: 'Via padrão', cell: (m) => (m.default_route ? ROUTE_LABEL[m.default_route] ?? m.default_route : '') },
        ]}
      />
    </>
  );
}

export function ProfessionalsPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listProfessionals(token), onError);
  const [filtered, query, setQuery] = useSearch(rows, (p) => [p.name, p.registration, p.email]);
  return (
    <>
      <PageHeader title="Profissionais" description="Equipe com acesso aos apps." actions={<RefreshButton onClick={reload} />} />
      <ErrorAlert error={error} />
      <SearchInput value={query} onChange={setQuery} placeholder="Nome, registro, e-mail..." />
      <DataTable
        failed={Boolean(error)}
        rows={filtered}
        rowKey={(p) => p.id}
        empty={query ? 'Nenhum profissional encontrado.' : 'Nenhum profissional.'}
        columns={[
          { header: 'Registro', cell: (p) => <span className="font-mono text-xs">{p.registration}</span> },
          { header: 'Nome', cell: (p) => <span className="font-medium">{p.name}</span> },
          { header: 'Papel', cell: (p) => ROLE_LABEL[p.role] ?? p.role },
          { header: 'E-mail', cell: (p) => p.email },
          {
            header: 'Situação',
            cell: (p) =>
              p.active ? (
                <Badge className="bg-success/15 text-success">Ativo</Badge>
              ) : (
                <Badge variant="secondary">Inativo</Badge>
              ),
          },
        ]}
      />
    </>
  );
}

const PAGE_SIZE = 50;

function StatusBadge({ status }: { status: number | null }) {
  if (status === null) return <Badge variant="outline">sem resposta</Badge>;
  if (status < 400) return <Badge className="bg-success/15 font-mono text-success">{status}</Badge>;
  if (status < 500) return <Badge className="bg-warning/20 font-mono text-warning-foreground dark:text-warning">{status}</Badge>;
  return <Badge variant="destructive" className="font-mono">{status}</Badge>;
}

export function AuditPage({ token, onError }: PageProps) {
  const [filter, setFilter] = useState<AccessLogFilter>({ offset: 0 });
  const [page, error, reload] = useApi(() => listAccessLogs({ ...filter, limit: PAGE_SIZE }, token), onError, [
    JSON.stringify(filter),
  ]);
  const set = (patch: AccessLogFilter) => setFilter({ ...filter, ...patch, offset: 0 });
  const offset = filter.offset ?? 0;

  return (
    <>
      <PageHeader
        title="Auditoria"
        description="Registro de acesso de todos os serviços (audit.access_log), do servidor e dos dispositivos offline."
        actions={<RefreshButton onClick={reload} />}
      />
      <Card className="py-3">
        <CardContent className="flex flex-wrap items-end gap-3 px-3">
          <Field className="w-full sm:w-44">
            <FieldLabel htmlFor="f-service">Serviço</FieldLabel>
            <NativeSelect
              id="f-service"
              className="w-full"
              value={filter.service ?? ''}
              onChange={(e) => set({ service: (e.target.value || undefined) as AccessLogFilter['service'] })}
            >
              <NativeSelectOption value="">Todos</NativeSelectOption>
              <NativeSelectOption value="auth">auth</NativeSelectOption>
              <NativeSelectOption value="clinical">clinical</NativeSelectOption>
              <NativeSelectOption value="document">document</NativeSelectOption>
            </NativeSelect>
          </Field>
          <Field className="w-full sm:w-44">
            <FieldLabel htmlFor="f-source">Origem</FieldLabel>
            <NativeSelect
              id="f-source"
              className="w-full"
              value={filter.source ?? ''}
              onChange={(e) => set({ source: (e.target.value || undefined) as AccessLogFilter['source'] })}
            >
              <NativeSelectOption value="">Todas</NativeSelectOption>
              <NativeSelectOption value="server">servidor</NativeSelectOption>
              <NativeSelectOption value="client">client (offline)</NativeSelectOption>
            </NativeSelect>
          </Field>
          <Field className="w-full sm:w-52">
            <FieldLabel htmlFor="f-professional">Profissional</FieldLabel>
            <Input
              id="f-professional"
              defaultValue={filter.professional_id ?? ''}
              placeholder="ex.: RES0001"
              onBlur={(e) => set({ professional_id: e.target.value.trim() || undefined })}
              onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()}
            />
          </Field>
        </CardContent>
      </Card>
      <ErrorAlert error={error} />
      <DataTable
        failed={Boolean(error)}
        rows={page?.items ?? null}
        rowKey={(l) => l.id}
        empty="Nenhum registro."
        columns={[
          { header: 'Horário', cell: (l) => formatDateTime(l.timestamp), className: 'whitespace-nowrap' },
          { header: 'Serviço', cell: (l) => <Badge variant="outline">{l.service}</Badge> },
          { header: 'Origem', cell: (l) => (l.source === 'client' ? 'client' : 'servidor') },
          { header: 'Profissional', cell: (l) => <span className="font-mono text-xs">{l.professional_id}</span> },
          {
            header: 'Requisição',
            cell: (l) => (
              <span className="font-mono text-xs">
                <span className="font-semibold">{l.method}</span> {l.route}
              </span>
            ),
          },
          { header: 'Status', cell: (l) => <StatusBadge status={l.status} /> },
          { header: 'Duração', cell: (l) => (l.duration_ms != null ? `${l.duration_ms} ms` : ''), className: 'text-right tabular-nums' },
          { header: 'IP', cell: (l) => <span className="font-mono text-xs">{l.ip}</span> },
          { header: 'Request ID', cell: (l) => <span className="font-mono text-xs text-muted-foreground">{l.request_id}</span> },
        ]}
      />
      <div className="flex items-center justify-between">
        <p className="text-sm text-muted-foreground">Página {offset / PAGE_SIZE + 1}</p>
        <div className="flex gap-2">
          <Button
            variant="outline"
            size="sm"
            disabled={offset === 0}
            onClick={() => setFilter({ ...filter, offset: Math.max(0, offset - PAGE_SIZE) })}
          >
            <ChevronLeftIcon />
            Anterior
          </Button>
          <Button
            variant="outline"
            size="sm"
            disabled={(page?.items.length ?? 0) < PAGE_SIZE}
            onClick={() => setFilter({ ...filter, offset: offset + PAGE_SIZE })}
          >
            Próxima
            <ChevronRightIcon />
          </Button>
        </div>
      </div>
    </>
  );
}
