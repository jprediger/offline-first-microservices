import { useEffect, useState, type ReactNode } from 'react';
import {
  downloadReportPdf,
  emailReport,
  listAccessLogs,
  listEncounters,
  listMedicalRecords,
  listMedications,
  listProfessionals,
  type AccessLogFilter,
} from '@medicalfield/shared';
import { styles, type PageProps } from './App.tsx';

// Telas de listagem do portal. Os dados vêm direto da API (o portal é sempre online).

const dateTime = (iso: string | null | undefined) => (iso ? new Date(iso).toLocaleString('pt-BR') : '');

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

function Table<T>({ rows, columns, empty }: { rows: T[] | null; columns: [string, (row: T) => ReactNode][]; empty: string }) {
  if (rows === null) return <p>Carregando...</p>;
  if (rows.length === 0) return <p>{empty}</p>;
  return (
    <table style={styles.table}>
      <thead>
        <tr>{columns.map(([h]) => <th key={h} style={styles.cell}>{h}</th>)}</tr>
      </thead>
      <tbody>
        {rows.map((row, i) => (
          <tr key={i}>{columns.map(([h, cell]) => <td key={h} style={styles.cell}>{cell(row)}</td>)}</tr>
        ))}
      </tbody>
    </table>
  );
}

function Header({ title, error, reload }: { title: string; error: string; reload: () => void }) {
  return (
    <>
      <h2>
        {title} <button onClick={reload}>Atualizar</button>
      </h2>
      {error && <p style={{ color: '#b91c1c' }}>{error}</p>}
    </>
  );
}

const TRIAGE: Record<string, string> = {
  red: 'Vermelho', orange: 'Laranja', yellow: 'Amarelo', green: 'Verde', blue: 'Azul', black: 'Preto',
};

export function EncountersPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listEncounters(token), onError);
  const [notice, setNotice] = useState('');

  async function pdf(id: string) {
    try {
      const url = URL.createObjectURL(await downloadReportPdf(id, token));
      const a = document.createElement('a');
      a.href = url;
      a.download = `ficha-${id}.pdf`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 60_000); // revogar na hora pode cancelar o download
    } catch (err) {
      setNotice(onError(err));
    }
  }

  async function email(id: string) {
    const to = window.prompt('Enviar a ficha para qual e-mail? Deixe em branco para o e-mail do paciente.');
    if (to === null) return; // cancelado
    try {
      const sent = await emailReport(id, token, to.trim() || undefined);
      setNotice(`Ficha enviada para ${sent.to}.`);
    } catch (err) {
      setNotice(onError(err));
    }
  }

  return (
    <section>
      <Header title="Atendimentos" error={error} reload={reload} />
      {notice && <p>{notice}</p>}
      <Table
        rows={rows}
        empty="Nenhum atendimento."
        columns={[
          ['Início', (e) => dateTime(e.started_at)],
          ['Paciente', (e) => e.patient_name],
          ['Queixa', (e) => e.chief_complaint],
          ['Triagem', (e) => `${e.triage_protocol === 'start' ? 'START' : 'Manchester'} · ${TRIAGE[e.triage_color] ?? e.triage_color}`],
          ['Local', (e) => e.location],
          ['Profissional', (e) => e.professional_id],
          ['Medicações', (e) => e.medication_administrations.map((m) => `${m.medication_name ?? ''} ${m.dose} ${m.dose_unit}`).join(', ')],
          ['Recebido', (e) => dateTime(e.received_at)],
          [
            'Ficha',
            (e) => (
              <span style={{ whiteSpace: 'nowrap' }}>
                <button onClick={() => void pdf(e.id)}>PDF</button>{' '}
                <button onClick={() => void email(e.id)}>E-mail</button>
              </span>
            ),
          ],
        ]}
      />
    </section>
  );
}

export function MedicalRecordsPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listMedicalRecords(token), onError);
  return (
    <section>
      <Header title="Prontuários" error={error} reload={reload} />
      <Table
        rows={rows}
        empty="Nenhum prontuário."
        columns={[
          ['Paciente', (r) => r.patient?.name],
          ['Nascimento', (r) => r.patient?.birth_date ?? (r.patient?.estimated_age != null ? `~${r.patient.estimated_age} anos` : '')],
          ['Tipo sanguíneo', (r) => r.blood_type],
          ['Alergias', (r) => r.allergies?.join(', ')],
          ['Comorbidades', (r) => r.comorbidities?.join(', ')],
          ['Uso contínuo', (r) => r.continuous_medications?.join(', ')],
          ['Criado', (r) => `${dateTime(r.created_at)} ${r.created_by ?? ''}`],
        ]}
      />
    </section>
  );
}

export function MedicationsPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listMedications(token), onError);
  return (
    <section>
      <Header title="Medicamentos" error={error} reload={reload} />
      <Table
        rows={rows}
        empty="Nenhum medicamento."
        columns={[
          ['Nome', (m) => m.name],
          ['Princípio ativo', (m) => m.active_ingredient],
          ['Apresentação', (m) => m.presentation],
          ['Via padrão', (m) => m.default_route],
        ]}
      />
    </section>
  );
}

export function ProfessionalsPage({ token, onError }: PageProps) {
  const [rows, error, reload] = useApi(() => listProfessionals(token), onError);
  return (
    <section>
      <Header title="Profissionais" error={error} reload={reload} />
      <Table
        rows={rows}
        empty="Nenhum profissional."
        columns={[
          ['Registro', (p) => p.registration],
          ['Nome', (p) => p.name],
          ['Papel', (p) => p.role],
          ['E-mail', (p) => p.email],
          ['Ativo', (p) => (p.active ? 'sim' : 'não')],
        ]}
      />
    </section>
  );
}

const PAGE_SIZE = 50;

export function AuditPage({ token, onError }: PageProps) {
  const [filter, setFilter] = useState<AccessLogFilter>({ offset: 0 });
  const [page, error, reload] = useApi(() => listAccessLogs({ ...filter, limit: PAGE_SIZE }, token), onError, [
    JSON.stringify(filter),
  ]);
  const set = (patch: AccessLogFilter) => setFilter({ ...filter, ...patch, offset: 0 });
  const offset = filter.offset ?? 0;

  return (
    <section>
      <Header title="Auditoria (audit.access_log)" error={error} reload={reload} />
      <div style={{ display: 'flex', gap: '1rem', marginBottom: '1rem' }}>
        <label>
          Serviço{' '}
          <select value={filter.service ?? ''} onChange={(e) => set({ service: (e.target.value || undefined) as AccessLogFilter['service'] })}>
            <option value="">Todos</option>
            <option value="auth">auth</option>
            <option value="clinical">clinical</option>
            <option value="document">document</option>
          </select>
        </label>
        <label>
          Origem{' '}
          <select value={filter.source ?? ''} onChange={(e) => set({ source: (e.target.value || undefined) as AccessLogFilter['source'] })}>
            <option value="">Todas</option>
            <option value="server">servidor</option>
            <option value="client">client (offline)</option>
          </select>
        </label>
        <label>
          Profissional{' '}
          <input
            defaultValue={filter.professional_id ?? ''}
            placeholder="ex.: RES0001"
            onBlur={(e) => set({ professional_id: e.target.value.trim() || undefined })}
          />
        </label>
      </div>
      <Table
        rows={page?.items ?? null}
        empty="Nenhum registro."
        columns={[
          ['Horário', (l) => dateTime(l.timestamp)],
          ['Serviço', (l) => l.service],
          ['Origem', (l) => l.source],
          ['Profissional', (l) => l.professional_id],
          ['Requisição', (l) => `${l.method} ${l.route}`],
          ['Status', (l) => l.status ?? 'sem resposta'],
          ['Duração', (l) => (l.duration_ms != null ? `${l.duration_ms} ms` : '')],
          ['IP', (l) => l.ip],
          ['Request ID', (l) => l.request_id],
        ]}
      />
      <p>
        <button disabled={offset === 0} onClick={() => setFilter({ ...filter, offset: Math.max(0, offset - PAGE_SIZE) })}>
          Anterior
        </button>{' '}
        <button disabled={(page?.items.length ?? 0) < PAGE_SIZE} onClick={() => setFilter({ ...filter, offset: offset + PAGE_SIZE })}>
          Próxima
        </button>
      </p>
    </section>
  );
}
