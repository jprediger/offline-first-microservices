import { useState, type FormEvent } from 'react';
import type { DoseUnit, Route, Sex, TriageColor, TriageProtocol } from '@medicalfield/shared';
import type { ClinicalFacade } from '../data/clinical-facade.ts';
import type { SyncEngine, SyncStatus } from '../sync/sync-engine.ts';
import { styles, useLive } from './App.tsx';

// Telas do socorrista. Todas falam só com a ClinicalFacade (nunca com o Dexie ou a API).

const TRIAGE_COLORS: Record<TriageProtocol, [TriageColor, string][]> = {
  manchester: [['red', 'Vermelho'], ['orange', 'Laranja'], ['yellow', 'Amarelo'], ['green', 'Verde'], ['blue', 'Azul']],
  start: [['red', 'Vermelho'], ['yellow', 'Amarelo'], ['green', 'Verde'], ['black', 'Preto']],
};
const ROUTES: [Route, string][] = [
  ['oral', 'Oral'], ['intravenous', 'Intravenosa'], ['intramuscular', 'Intramuscular'],
  ['subcutaneous', 'Subcutânea'], ['sublingual', 'Sublingual'], ['intraosseous', 'Intraóssea'],
  ['inhalation', 'Inalatória'], ['intranasal', 'Intranasal'], ['topical', 'Tópica'], ['rectal', 'Retal'],
];
const DOSE_UNITS: DoseUnit[] = ['mg', 'mcg', 'g', 'mL', 'IU', 'drops', 'puffs'];
const BLOOD_TYPES = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];

const list = (s: string) => s.split(',').map((x) => x.trim()).filter(Boolean);
const num = (s: string) => (s.trim() === '' ? undefined : Number(s));
/** Valor de <input type="datetime-local"> (hora local) → ISO em UTC. */
const toIso = (local: string) => new Date(local).toISOString();
const nowLocal = () => {
  const d = new Date();
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 16);
};

function useSaved() {
  const [msg, setMsg] = useState('');
  return [msg, (text: string) => setMsg(text)] as const;
}

export function PatientForm({ facade }: { facade: ClinicalFacade }) {
  const [name, setName] = useState('');
  const [birthDate, setBirthDate] = useState('');
  const [sex, setSex] = useState<Sex>('unknown');
  const [cpf, setCpf] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [msg, setMsg] = useSaved();

  async function submit(e: FormEvent) {
    e.preventDefault();
    const p = await facade.createPatient({
      name: name.trim(),
      sex,
      birth_date: birthDate || undefined,
      cpf: cpf.replace(/\D/g, '') || undefined,
      phone: phone.trim() || undefined,
      email: email.trim() || undefined,
    });
    setMsg(`Pessoa "${p.name}" salva no dispositivo.`);
    setName(''); setBirthDate(''); setCpf(''); setPhone(''); setEmail('');
  }

  return (
    <form onSubmit={submit} style={styles.form}>
      <h2>Criar pessoa</h2>
      <label>Nome<input value={name} onChange={(e) => setName(e.target.value)} required /></label>
      <label>Data de nascimento<input type="date" value={birthDate} onChange={(e) => setBirthDate(e.target.value)} /></label>
      <label>
        Sexo
        <select value={sex} onChange={(e) => setSex(e.target.value as Sex)}>
          <option value="unknown">Não informado</option>
          <option value="female">Feminino</option>
          <option value="male">Masculino</option>
        </select>
      </label>
      <label>CPF (11 dígitos)<input value={cpf} onChange={(e) => setCpf(e.target.value)} inputMode="numeric" /></label>
      <label>Telefone<input value={phone} onChange={(e) => setPhone(e.target.value)} /></label>
      <label>E-mail (recebe a ficha)<input type="email" value={email} onChange={(e) => setEmail(e.target.value)} /></label>
      <button type="submit">Salvar pessoa</button>
      {msg && <p>{msg}</p>}
    </form>
  );
}

function PatientSelect({ facade, value, onChange }: { facade: ClinicalFacade; value: string; onChange: (id: string) => void }) {
  const patients = useLive(facade.patients, []);
  return (
    <label>
      Pessoa
      <select value={value} onChange={(e) => onChange(e.target.value)} required>
        <option value="">Selecione...</option>
        {patients.map((p) => (
          <option key={p.id} value={p.id}>{p.name}</option>
        ))}
      </select>
    </label>
  );
}

export function MedicalRecordForm({ facade }: { facade: ClinicalFacade }) {
  const [patientId, setPatientId] = useState('');
  const [bloodType, setBloodType] = useState('');
  const [allergies, setAllergies] = useState('');
  const [comorbidities, setComorbidities] = useState('');
  const [continuous, setContinuous] = useState('');
  const [notes, setNotes] = useState('');
  const [msg, setMsg] = useSaved();

  async function submit(e: FormEvent) {
    e.preventDefault();
    await facade.createMedicalRecord({
      patient_id: patientId,
      blood_type: bloodType || undefined,
      allergies: list(allergies),
      comorbidities: list(comorbidities),
      continuous_medications: list(continuous),
      notes: notes.trim() || undefined,
    });
    setMsg('Prontuário salvo no dispositivo.');
    setPatientId(''); setBloodType(''); setAllergies(''); setComorbidities(''); setContinuous(''); setNotes('');
  }

  return (
    <form onSubmit={submit} style={styles.form}>
      <h2>Criar prontuário</h2>
      <PatientSelect facade={facade} value={patientId} onChange={setPatientId} />
      <label>
        Tipo sanguíneo
        <select value={bloodType} onChange={(e) => setBloodType(e.target.value)}>
          <option value="">Não informado</option>
          {BLOOD_TYPES.map((b) => <option key={b}>{b}</option>)}
        </select>
      </label>
      <label>Alergias (separadas por vírgula)<input value={allergies} onChange={(e) => setAllergies(e.target.value)} /></label>
      <label>Comorbidades<input value={comorbidities} onChange={(e) => setComorbidities(e.target.value)} /></label>
      <label>Medicamentos de uso contínuo<input value={continuous} onChange={(e) => setContinuous(e.target.value)} /></label>
      <label>Observações<textarea value={notes} onChange={(e) => setNotes(e.target.value)} /></label>
      <button type="submit">Salvar prontuário</button>
      {msg && <p>{msg}</p>}
    </form>
  );
}

export function EncounterForm({ facade }: { facade: ClinicalFacade }) {
  const medications = useLive(facade.medications, []);
  const [patientId, setPatientId] = useState('');
  const [startedAt, setStartedAt] = useState(nowLocal);
  const [location, setLocation] = useState('');
  const [complaint, setComplaint] = useState('');
  const [protocol, setProtocol] = useState<TriageProtocol>('manchester');
  const [color, setColor] = useState<TriageColor>('green');
  const [destination, setDestination] = useState('');
  const [vitals, setVitals] = useState({ systolic: '', diastolic: '', heart: '', resp: '', spo2: '', temp: '' });
  const [glasgow, setGlasgow] = useState({ eye: '', verbal: '', motor: '' });
  const [med, setMed] = useState({ id: '', dose: '', unit: 'mg' as DoseUnit, route: 'oral' as Route });
  const [msg, setMsg] = useSaved();

  async function submit(e: FormEvent) {
    e.preventDefault();
    const started = toIso(startedAt);
    const hasGlasgow = glasgow.eye && glasgow.verbal && glasgow.motor;
    const assessment = {
      measured_at: started,
      systolic_bp: num(vitals.systolic),
      diastolic_bp: num(vitals.diastolic),
      heart_rate: num(vitals.heart),
      respiratory_rate: num(vitals.resp),
      spo2: num(vitals.spo2),
      temperature: num(vitals.temp),
      ...(hasGlasgow
        ? { glasgow_eye: Number(glasgow.eye), glasgow_verbal: Number(glasgow.verbal), glasgow_motor: Number(glasgow.motor) }
        : {}),
    };
    // Avaliação só entra se algum sinal vital ou o Glasgow foi preenchido.
    const measured = Object.entries(assessment).some(([k, v]) => k !== 'measured_at' && v !== undefined);
    await facade.createEncounter({
      patient_id: patientId,
      started_at: started,
      location: location.trim() || undefined,
      chief_complaint: complaint.trim(),
      triage_protocol: protocol,
      triage_color: color,
      destination: destination.trim() || undefined,
      assessments: measured ? [assessment] : [],
      medication_administrations: med.id
        ? [{ medication_id: med.id, administered_at: started, dose: Number(med.dose), dose_unit: med.unit, route: med.route }]
        : [],
    });
    setMsg('Atendimento salvo no dispositivo.');
    setComplaint(''); setLocation(''); setDestination(''); setStartedAt(nowLocal());
    setVitals({ systolic: '', diastolic: '', heart: '', resp: '', spo2: '', temp: '' });
    setGlasgow({ eye: '', verbal: '', motor: '' });
    setMed({ id: '', dose: '', unit: 'mg', route: 'oral' });
  }

  const vital = (key: keyof typeof vitals, label: string, step = '1') => (
    <label>
      {label}
      <input type="number" step={step} value={vitals[key]} onChange={(e) => setVitals({ ...vitals, [key]: e.target.value })} />
    </label>
  );
  const scale = (key: keyof typeof glasgow, label: string, max: number) => (
    <label>
      {label}
      <select value={glasgow[key]} onChange={(e) => setGlasgow({ ...glasgow, [key]: e.target.value })}>
        <option value="">-</option>
        {Array.from({ length: max }, (_, i) => <option key={i + 1}>{i + 1}</option>)}
      </select>
    </label>
  );

  return (
    <form onSubmit={submit} style={styles.form}>
      <h2>Registrar atendimento</h2>
      <PatientSelect facade={facade} value={patientId} onChange={setPatientId} />
      <label>Início<input type="datetime-local" value={startedAt} onChange={(e) => setStartedAt(e.target.value)} required /></label>
      <label>Local<input value={location} onChange={(e) => setLocation(e.target.value)} /></label>
      <label>Queixa principal<input value={complaint} onChange={(e) => setComplaint(e.target.value)} required /></label>
      <label>
        Protocolo de triagem
        <select
          value={protocol}
          onChange={(e) => {
            setProtocol(e.target.value as TriageProtocol);
            setColor('green');
          }}
        >
          <option value="manchester">Manchester</option>
          <option value="start">START</option>
        </select>
      </label>
      <label>
        Cor da triagem
        <select value={color} onChange={(e) => setColor(e.target.value as TriageColor)}>
          {TRIAGE_COLORS[protocol].map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <fieldset>
        <legend>Sinais vitais</legend>
        {vital('systolic', 'PA sistólica (mmHg)')}
        {vital('diastolic', 'PA diastólica (mmHg)')}
        {vital('heart', 'FC (bpm)')}
        {vital('resp', 'FR (irpm)')}
        {vital('spo2', 'SpO₂ (%)')}
        {vital('temp', 'Temperatura (°C)', '0.1')}
      </fieldset>
      <fieldset>
        <legend>Escala de Glasgow (os três ou nenhum)</legend>
        {scale('eye', 'Ocular', 4)}
        {scale('verbal', 'Verbal', 5)}
        {scale('motor', 'Motora', 6)}
      </fieldset>
      <fieldset>
        <legend>Medicamento administrado</legend>
        <label>
          Medicamento
          <select
            value={med.id}
            onChange={(e) => {
              const chosen = medications.find((m) => m.id === e.target.value);
              setMed({ ...med, id: e.target.value, route: chosen?.default_route ?? med.route });
            }}
          >
            <option value="">Nenhum</option>
            {medications.map((m) => (
              <option key={m.id} value={m.id}>
                {m.name}{m.presentation ? ` (${m.presentation})` : ''}
              </option>
            ))}
          </select>
        </label>
        {medications.length === 0 && <p>Nenhum medicamento baixado ainda: sincronize online uma vez.</p>}
        {med.id && (
          <>
            <label>Dose<input type="number" step="any" min="0" value={med.dose} onChange={(e) => setMed({ ...med, dose: e.target.value })} required /></label>
            <label>
              Unidade
              <select value={med.unit} onChange={(e) => setMed({ ...med, unit: e.target.value as DoseUnit })}>
                {DOSE_UNITS.map((u) => <option key={u}>{u}</option>)}
              </select>
            </label>
            <label>
              Via
              <select value={med.route} onChange={(e) => setMed({ ...med, route: e.target.value as Route })}>
                {ROUTES.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>
          </>
        )}
      </fieldset>
      <label>Destino<input value={destination} onChange={(e) => setDestination(e.target.value)} /></label>
      <button type="submit">Salvar atendimento</button>
      {msg && <p>{msg}</p>}
    </form>
  );
}

const ENTITY_LABEL = { patient: 'Pessoa', medicalRecord: 'Prontuário', encounter: 'Atendimento' };
const STATUS_LABEL = { pending: 'pendente', sending: 'enviando', failed: 'falhou' };

export function QueueScreen({ facade, engine, sync }: { facade: ClinicalFacade; engine: SyncEngine; sync: SyncStatus }) {
  const outbox = useLive(facade.outbox, []);
  const medications = useLive(facade.medications, []);
  const encounters = useLive(facade.encounters, []);

  return (
    <section>
      <h2>Fila de sincronização</h2>
      <p>
        <button onClick={() => void engine.requestSync()} disabled={sync.running}>Sincronizar agora</button>{' '}
        {outbox.some((o) => o.status === 'failed') && <button onClick={() => void facade.retryFailed()}>Tentar falhos de novo</button>}
      </p>
      <p>
        Último sync: {sync.lastSyncAt ? new Date(sync.lastSyncAt).toLocaleString('pt-BR') : 'nunca'}
        {sync.lastError && <span style={styles.warn}> · {sync.lastError}</span>}
      </p>
      {outbox.length === 0 ? (
        <p>Nada pendente: tudo foi enviado ao servidor.</p>
      ) : (
        <table style={styles.table}>
          <thead>
            <tr><th>#</th><th>Registro</th><th>Criado em</th><th>Situação</th><th>Tentativas</th><th>Erro</th></tr>
          </thead>
          <tbody>
            {outbox.map((o) => (
              <tr key={o.seq}>
                <td>{o.seq}</td>
                <td>{ENTITY_LABEL[o.entity]}</td>
                <td>{new Date(o.createdAt).toLocaleString('pt-BR')}</td>
                <td>{STATUS_LABEL[o.status]}</td>
                <td>{o.attempts}</td>
                <td>{o.lastError ?? ''}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <h3>Dados no dispositivo</h3>
      <p>{medications.length} medicamentos · {encounters.length} atendimentos</p>
      <ul>
        {encounters.slice(0, 20).map((e) => (
          <li key={e.id}>
            {new Date(e.started_at).toLocaleString('pt-BR')} · {e.patient_name ?? 'paciente'} · {e.chief_complaint} ({e.triage_color})
          </li>
        ))}
      </ul>
    </section>
  );
}
