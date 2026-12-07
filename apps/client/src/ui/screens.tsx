import { cloneElement, useEffect, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from 'react';
import {
  AlertCircleIcon,
  CircleCheckIcon,
  ClipboardListIcon,
  CloudOffIcon,
  PillIcon,
  RefreshCwIcon,
  RotateCcwIcon,
  SaveIcon,
} from 'lucide-react';
import { ValidationError, type DoseUnit, type FieldErrors, type Route, type Sex, type TriageColor, type TriageProtocol } from '@medicalfield/shared';
import {
  BLOOD_TYPES,
  DOSE_UNITS,
  DataTable,
  PROTOCOL_LABEL,
  PageHeader,
  ROUTE_LABEL,
  SEX_LABEL,
  StatCard,
  TRIAGE_COLORS,
  TRIAGE_COLOR_CLASS,
  TRIAGE_LABEL,
  TriageBadge,
  cn,
  formatDateTime,
  toast,
} from '@medicalfield/ui';
import { Alert, AlertDescription } from '@medicalfield/ui/components/alert';
import { Badge } from '@medicalfield/ui/components/badge';
import { Button } from '@medicalfield/ui/components/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@medicalfield/ui/components/card';
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@medicalfield/ui/components/field';
import { Input } from '@medicalfield/ui/components/input';
import { NativeSelect, NativeSelectOption } from '@medicalfield/ui/components/native-select';
import { Textarea } from '@medicalfield/ui/components/textarea';
import type { ClinicalFacade } from '../data/clinical-facade.ts';
import type { SyncEngine, SyncStatus } from '../sync/sync-engine.ts';
import { useLive } from './App.tsx';

// Telas do socorrista. Todas falam só com a ClinicalFacade (nunca com o Dexie ou a API).

const ROUTES = Object.entries(ROUTE_LABEL) as [Route, string][];

const list = (s: string) => s.split(',').map((x) => x.trim()).filter(Boolean);
const num = (s: string) => (s.trim() === '' ? undefined : Number(s));
/** Valor de <input type="datetime-local"> (hora local) → ISO em UTC. Vazio ou inválido vira "" (a validação acusa). */
const toIso = (local: string) => {
  const date = new Date(local);
  return Number.isNaN(date.getTime()) ? '' : date.toISOString();
};
const nowLocal = () => {
  const d = new Date();
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 16);
};

/** Avisa que o registro ficou no dispositivo (o envio é com a fila). */
const saved = (title: string) => toast.success(title, { description: 'Vai para o servidor pela fila de sincronização.' });

function Section({ title, description, children }: { title: string; description?: string; children: ReactNode }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>{title}</CardTitle>
        {description && <CardDescription>{description}</CardDescription>}
      </CardHeader>
      <CardContent>{children}</CardContent>
    </Card>
  );
}

/** Rodapé fixo com o botão de salvar: fica à mão no celular, mesmo com o formulário longo. */
function SubmitBar({ label }: { label: string }) {
  return (
    <div className="sticky bottom-0 z-10 -mx-4 flex justify-end border-t bg-background/80 px-4 py-3 backdrop-blur md:-mx-6 md:px-6">
      <Button type="submit" size="lg" className="w-full sm:w-auto">
        <SaveIcon />
        {label}
      </Button>
    </div>
  );
}

/**
 * Campo com rótulo ligado ao controle pelo id. Com `error`, o controle (filho único) ganha
 * aria-invalid e aponta para a mensagem, que aparece no lugar da dica.
 */
function F({
  id,
  label,
  hint,
  error,
  children,
  className,
}: {
  id: string;
  label: string;
  hint?: string;
  error?: string;
  children: ReactElement<{ 'aria-invalid'?: boolean; 'aria-describedby'?: string }>;
  className?: string;
}) {
  const errorId = `${id}-error`;
  return (
    <Field className={className} data-invalid={error ? true : undefined}>
      <FieldLabel htmlFor={id}>{label}</FieldLabel>
      {error ? cloneElement(children, { 'aria-invalid': true, 'aria-describedby': errorId }) : children}
      {error ? <FieldError id={errorId}>{error}</FieldError> : hint && <FieldDescription>{hint}</FieldDescription>}
    </Field>
  );
}

/** Primeiro erro de uma lista (ex.: "allergies[2]") ou da lista inteira ("allergies"). */
const listError = (errors: FieldErrors, field: string) =>
  errors[field] ?? Object.entries(errors).find(([key]) => key.startsWith(`${field}[`))?.[1];

/**
 * Envio dos formulários: a fachada valida com as regras do servidor e recusa com ValidationError.
 * Os erros vão para os campos e o foco vai ao primeiro inválido; nada foi gravado nem enfileirado.
 */
function useValidatedSubmit() {
  const [errors, setErrors] = useState<FieldErrors>({});
  const formRef = useRef<HTMLFormElement>(null);

  useEffect(() => {
    if (Object.keys(errors).length > 0) formRef.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  }, [errors]);

  const submit = (save: () => Promise<void>) => async (e: FormEvent) => {
    e.preventDefault();
    try {
      await save();
      setErrors({});
    } catch (err) {
      if (!(err instanceof ValidationError)) throw err;
      setErrors(err.errors);
      toast.error('Corrija os campos destacados.', { description: 'Nada foi gravado: o servidor recusaria esses dados no sync.' });
    }
  };

  return { errors, formRef, submit };
}

export function PatientForm({ facade }: { facade: ClinicalFacade }) {
  const [name, setName] = useState('');
  const [birthDate, setBirthDate] = useState('');
  const [sex, setSex] = useState<Sex>('unknown');
  const [cpf, setCpf] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const { errors, formRef, submit } = useValidatedSubmit();

  const save = submit(async () => {
    const p = await facade.createPatient({
      name: name.trim(),
      sex,
      birth_date: birthDate || undefined,
      cpf: cpf.replace(/\D/g, '') || undefined,
      phone: phone.trim() || undefined,
      email: email.trim() || undefined,
    });
    saved(`Pessoa "${p.name}" salva no dispositivo.`);
    setName(''); setBirthDate(''); setCpf(''); setPhone(''); setEmail('');
  });

  return (
    <form ref={formRef} onSubmit={save} noValidate className="flex flex-col gap-4">
      <PageHeader title="Criar pessoa" description="Paciente atendido. Funciona sem conexão." />
      <Section title="Identificação">
        <FieldGroup className="grid gap-4 sm:grid-cols-2">
          <F id="p-name" label="Nome" error={errors.name} className="sm:col-span-2">
            <Input id="p-name" value={name} onChange={(e) => setName(e.target.value)} required />
          </F>
          <F id="p-birth" label="Data de nascimento" error={errors.birth_date}>
            <Input id="p-birth" type="date" value={birthDate} onChange={(e) => setBirthDate(e.target.value)} />
          </F>
          <F id="p-sex" label="Sexo" error={errors.sex}>
            <NativeSelect id="p-sex" className="w-full" value={sex} onChange={(e) => setSex(e.target.value as Sex)}>
              {(Object.entries(SEX_LABEL) as [Sex, string][]).map(([value, label]) => (
                <NativeSelectOption key={value} value={value}>{label}</NativeSelectOption>
              ))}
            </NativeSelect>
          </F>
          <F id="p-cpf" label="CPF" hint="11 dígitos, com ou sem pontuação." error={errors.cpf}>
            <Input id="p-cpf" value={cpf} onChange={(e) => setCpf(e.target.value)} inputMode="numeric" />
          </F>
          <F id="p-phone" label="Telefone" error={errors.phone}>
            <Input id="p-phone" type="tel" value={phone} onChange={(e) => setPhone(e.target.value)} />
          </F>
          <F id="p-email" label="E-mail" hint="Recebe a ficha do atendimento." error={errors.email} className="sm:col-span-2">
            <Input id="p-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} />
          </F>
        </FieldGroup>
      </Section>
      <SubmitBar label="Salvar pessoa" />
    </form>
  );
}

function PatientSelect({
  facade,
  value,
  onChange,
  error,
}: {
  facade: ClinicalFacade;
  value: string;
  onChange: (id: string) => void;
  error?: string;
}) {
  const patients = useLive(facade.patients, []);
  return (
    <F
      id="patient"
      label="Pessoa"
      error={error}
      hint={patients.length === 0 ? 'Nenhuma pessoa no dispositivo: crie uma ou sincronize.' : undefined}
    >
      <NativeSelect id="patient" className="w-full" value={value} onChange={(e) => onChange(e.target.value)} required>
        <NativeSelectOption value="">Selecione...</NativeSelectOption>
        {patients.map((p) => (
          <NativeSelectOption key={p.id} value={p.id}>{p.name}</NativeSelectOption>
        ))}
      </NativeSelect>
    </F>
  );
}

export function MedicalRecordForm({ facade }: { facade: ClinicalFacade }) {
  const [patientId, setPatientId] = useState('');
  const [bloodType, setBloodType] = useState('');
  const [allergies, setAllergies] = useState('');
  const [comorbidities, setComorbidities] = useState('');
  const [continuous, setContinuous] = useState('');
  const [notes, setNotes] = useState('');
  const { errors, formRef, submit } = useValidatedSubmit();

  const save = submit(async () => {
    await facade.createMedicalRecord({
      patient_id: patientId,
      blood_type: bloodType || undefined,
      allergies: list(allergies),
      comorbidities: list(comorbidities),
      continuous_medications: list(continuous),
      notes: notes.trim() || undefined,
    });
    saved('Prontuário salvo no dispositivo.');
    setPatientId(''); setBloodType(''); setAllergies(''); setComorbidities(''); setContinuous(''); setNotes('');
  });

  return (
    <form ref={formRef} onSubmit={save} noValidate className="flex flex-col gap-4">
      <PageHeader title="Criar prontuário" description="Dados clínicos de base do paciente." />
      <Section title="Paciente">
        <FieldGroup className="grid gap-4 sm:grid-cols-2">
          <PatientSelect facade={facade} value={patientId} onChange={setPatientId} error={errors.patient_id} />
          <F id="r-blood" label="Tipo sanguíneo" error={errors.blood_type}>
            <NativeSelect id="r-blood" className="w-full" value={bloodType} onChange={(e) => setBloodType(e.target.value)}>
              <NativeSelectOption value="">Não informado</NativeSelectOption>
              {BLOOD_TYPES.map((b) => <NativeSelectOption key={b} value={b}>{b}</NativeSelectOption>)}
            </NativeSelect>
          </F>
        </FieldGroup>
      </Section>
      <Section title="Histórico" description="Separe os itens por vírgula.">
        <FieldGroup className="grid gap-4 sm:grid-cols-2">
          <F id="r-allergies" label="Alergias" error={listError(errors, 'allergies')}>
            <Input id="r-allergies" placeholder="ex.: dipirona, penicilina" value={allergies} onChange={(e) => setAllergies(e.target.value)} />
          </F>
          <F id="r-comorbidities" label="Comorbidades" error={listError(errors, 'comorbidities')}>
            <Input id="r-comorbidities" placeholder="ex.: hipertensão" value={comorbidities} onChange={(e) => setComorbidities(e.target.value)} />
          </F>
          <F id="r-continuous" label="Medicamentos de uso contínuo" error={listError(errors, 'continuous_medications')} className="sm:col-span-2">
            <Input id="r-continuous" value={continuous} onChange={(e) => setContinuous(e.target.value)} />
          </F>
          <F id="r-notes" label="Observações" error={errors.notes} className="sm:col-span-2">
            <Textarea id="r-notes" value={notes} onChange={(e) => setNotes(e.target.value)} />
          </F>
        </FieldGroup>
      </Section>
      <SubmitBar label="Salvar prontuário" />
    </form>
  );
}

function TriageColorPicker({
  protocol,
  value,
  onChange,
  error,
}: {
  protocol: TriageProtocol;
  value: TriageColor;
  onChange: (c: TriageColor) => void;
  error?: string;
}) {
  return (
    <fieldset className="grid gap-2 sm:col-span-2">
      <legend className="mb-2 text-sm font-medium">Cor da triagem</legend>
      <div className="flex flex-wrap gap-2">
        {TRIAGE_COLORS[protocol].map((c) => (
          <label
            key={c}
            className="flex h-9 cursor-pointer items-center gap-2 rounded-lg border px-3 text-sm transition-colors select-none hover:bg-muted has-checked:border-transparent has-checked:bg-muted has-checked:font-medium has-checked:ring-2 has-checked:ring-foreground/60 has-focus-visible:ring-3 has-focus-visible:ring-ring/50"
          >
            <input type="radio" name="triage-color" value={c} checked={value === c} onChange={() => onChange(c)} className="sr-only" />
            <span aria-hidden className={cn('size-3 rounded-full ring-1 ring-black/10', TRIAGE_COLOR_CLASS[c])} />
            {TRIAGE_LABEL[c]}
          </label>
        ))}
      </div>
      {error && <FieldError>{error}</FieldError>}
    </fieldset>
  );
}

const EMPTY_VITALS = { systolic: '', diastolic: '', heart: '', resp: '', spo2: '', temp: '' };
const EMPTY_GLASGOW = { eye: '', verbal: '', motor: '' };

export function EncounterForm({ facade }: { facade: ClinicalFacade }) {
  const medications = useLive(facade.medications, []);
  const [patientId, setPatientId] = useState('');
  const [startedAt, setStartedAt] = useState(nowLocal);
  const [location, setLocation] = useState('');
  const [complaint, setComplaint] = useState('');
  const [protocol, setProtocol] = useState<TriageProtocol>('manchester');
  const [color, setColor] = useState<TriageColor>('green');
  const [destination, setDestination] = useState('');
  const [vitals, setVitals] = useState(EMPTY_VITALS);
  const [glasgow, setGlasgow] = useState(EMPTY_GLASGOW);
  const [med, setMed] = useState({ id: '', dose: '', unit: 'mg' as DoseUnit, route: 'oral' as Route });

  const { errors, formRef, submit } = useValidatedSubmit();
  const hasGlasgow = Boolean(glasgow.eye && glasgow.verbal && glasgow.motor);
  const glasgowTotal = Number(glasgow.eye) + Number(glasgow.verbal) + Number(glasgow.motor);
  const assessmentError = (field: string) => errors[`assessments[0].${field}`];
  const medError = (field: string) => errors[`medication_administrations[0].${field}`];

  const save = submit(async () => {
    const started = toIso(startedAt);
    const assessment = {
      measured_at: started,
      systolic_bp: num(vitals.systolic),
      diastolic_bp: num(vitals.diastolic),
      heart_rate: num(vitals.heart),
      respiratory_rate: num(vitals.resp),
      spo2: num(vitals.spo2),
      temperature: num(vitals.temp),
      // Glasgow incompleto também vai: a validação pede os três juntos (antes era descartado sem aviso).
      glasgow_eye: num(glasgow.eye),
      glasgow_verbal: num(glasgow.verbal),
      glasgow_motor: num(glasgow.motor),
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
    saved('Atendimento salvo no dispositivo.');
    setComplaint(''); setLocation(''); setDestination(''); setStartedAt(nowLocal());
    setVitals(EMPTY_VITALS);
    setGlasgow(EMPTY_GLASGOW);
    setMed({ id: '', dose: '', unit: 'mg', route: 'oral' });
  });

  const VITAL_FIELD: Record<keyof typeof vitals, string> = {
    systolic: 'systolic_bp', diastolic: 'diastolic_bp', heart: 'heart_rate', resp: 'respiratory_rate', spo2: 'spo2', temp: 'temperature',
  };
  const vital = (key: keyof typeof vitals, label: string, unit: string, step = '1') => (
    <F id={`v-${key}`} label={label} hint={unit} error={assessmentError(VITAL_FIELD[key])}>
      <Input
        id={`v-${key}`}
        type="number"
        inputMode="decimal"
        step={step}
        value={vitals[key]}
        onChange={(e) => setVitals({ ...vitals, [key]: e.target.value })}
      />
    </F>
  );
  const scale = (key: keyof typeof glasgow, label: string, max: number) => (
    <F id={`g-${key}`} label={label} hint={`1 a ${max}`} error={assessmentError(`glasgow_${key}`)}>
      <NativeSelect id={`g-${key}`} className="w-full" value={glasgow[key]} onChange={(e) => setGlasgow({ ...glasgow, [key]: e.target.value })}>
        <NativeSelectOption value="">-</NativeSelectOption>
        {Array.from({ length: max }, (_, i) => (
          <NativeSelectOption key={i + 1} value={String(i + 1)}>{i + 1}</NativeSelectOption>
        ))}
      </NativeSelect>
    </F>
  );

  return (
    <form ref={formRef} onSubmit={save} noValidate className="flex flex-col gap-4">
      <PageHeader title="Registrar atendimento" description="Avaliação, triagem e medicação. Grava no dispositivo, com ou sem sinal." />
      <div className="grid gap-4 xl:grid-cols-2">
        <Section title="Identificação">
          <FieldGroup className="grid gap-4 sm:grid-cols-2">
            <PatientSelect facade={facade} value={patientId} onChange={setPatientId} error={errors.patient_id} />
            <F id="e-started" label="Início" error={errors.started_at}>
              <Input id="e-started" type="datetime-local" value={startedAt} onChange={(e) => setStartedAt(e.target.value)} required />
            </F>
            <F id="e-complaint" label="Queixa principal" error={errors.chief_complaint} className="sm:col-span-2">
              <Input id="e-complaint" value={complaint} onChange={(e) => setComplaint(e.target.value)} required />
            </F>
            <F id="e-location" label="Local" error={errors.location}>
              <Input id="e-location" placeholder="ex.: BR-386, km 350" value={location} onChange={(e) => setLocation(e.target.value)} />
            </F>
            <F id="e-destination" label="Destino" error={errors.destination}>
              <Input id="e-destination" placeholder="ex.: Hospital Bruno Born" value={destination} onChange={(e) => setDestination(e.target.value)} />
            </F>
          </FieldGroup>
        </Section>

        <Section title="Triagem">
          <FieldGroup className="grid gap-4 sm:grid-cols-2">
            <F id="e-protocol" label="Protocolo de triagem" error={errors.triage_protocol} className="sm:col-span-2">
              <NativeSelect
                id="e-protocol"
                className="w-full"
                value={protocol}
                onChange={(e) => {
                  setProtocol(e.target.value as TriageProtocol);
                  setColor('green');
                }}
              >
                {(Object.entries(PROTOCOL_LABEL) as [TriageProtocol, string][]).map(([value, label]) => (
                  <NativeSelectOption key={value} value={value}>{label}</NativeSelectOption>
                ))}
              </NativeSelect>
            </F>
            <TriageColorPicker protocol={protocol} value={color} onChange={setColor} error={errors.triage_color} />
          </FieldGroup>
        </Section>

        <Section title="Sinais vitais" description="Preencha os que foram medidos.">
          <FieldGroup className="grid grid-cols-2 gap-4 sm:grid-cols-3">
            {vital('systolic', 'PA sistólica', 'mmHg')}
            {vital('diastolic', 'PA diastólica', 'mmHg')}
            {vital('heart', 'FC', 'bpm')}
            {vital('resp', 'FR', 'irpm')}
            {vital('spo2', 'SpO₂', '%')}
            {vital('temp', 'Temperatura', '°C', '0.1')}
          </FieldGroup>
        </Section>

        <Section title="Escala de Glasgow" description="Os três ou nenhum.">
          <FieldGroup className="grid grid-cols-3 gap-4">
            {scale('eye', 'Ocular', 4)}
            {scale('verbal', 'Verbal', 5)}
            {scale('motor', 'Motora', 6)}
          </FieldGroup>
          {assessmentError('glasgow') && <FieldError className="mt-3">{assessmentError('glasgow')}</FieldError>}
          {hasGlasgow && (
            <div className="mt-4 flex items-center justify-between rounded-lg bg-muted px-3 py-2 text-sm">
              <span className="text-muted-foreground">Pontuação</span>
              <Badge variant={glasgowTotal <= 8 ? 'destructive' : 'secondary'} className="text-sm">
                Total: {glasgowTotal}
              </Badge>
            </div>
          )}
        </Section>

        <Section title="Medicamento administrado">
          <FieldGroup className="grid gap-4 sm:grid-cols-3">
            <F
              id="m-medication"
              label="Medicamento"
              error={medError('medication_id')}
              className="sm:col-span-3"
              hint={medications.length === 0 ? 'Nenhum medicamento baixado ainda: sincronize online uma vez.' : undefined}
            >
              <NativeSelect
                id="m-medication"
                className="w-full"
                value={med.id}
                onChange={(e) => {
                  const chosen = medications.find((m) => m.id === e.target.value);
                  setMed({ ...med, id: e.target.value, route: chosen?.default_route ?? med.route });
                }}
              >
                <NativeSelectOption value="">Nenhum</NativeSelectOption>
                {medications.map((m) => (
                  <NativeSelectOption key={m.id} value={m.id}>
                    {m.name}{m.presentation ? ` (${m.presentation})` : ''}
                  </NativeSelectOption>
                ))}
              </NativeSelect>
            </F>
            {med.id && (
              <>
                <F id="m-dose" label="Dose" error={medError('dose')}>
                  <Input id="m-dose" type="number" inputMode="decimal" step="any" min="0" value={med.dose} onChange={(e) => setMed({ ...med, dose: e.target.value })} required />
                </F>
                <F id="m-unit" label="Unidade" error={medError('dose_unit')}>
                  <NativeSelect id="m-unit" className="w-full" value={med.unit} onChange={(e) => setMed({ ...med, unit: e.target.value as DoseUnit })}>
                    {DOSE_UNITS.map((u) => <NativeSelectOption key={u} value={u}>{u}</NativeSelectOption>)}
                  </NativeSelect>
                </F>
                <F id="m-route" label="Via" error={medError('route')}>
                  <NativeSelect id="m-route" className="w-full" value={med.route} onChange={(e) => setMed({ ...med, route: e.target.value as Route })}>
                    {ROUTES.map(([value, label]) => <NativeSelectOption key={value} value={value}>{label}</NativeSelectOption>)}
                  </NativeSelect>
                </F>
              </>
            )}
          </FieldGroup>
        </Section>
      </div>
      <SubmitBar label="Salvar atendimento" />
    </form>
  );
}

const ENTITY_LABEL = { patient: 'Pessoa', medicalRecord: 'Prontuário', encounter: 'Atendimento' };
const STATUS_LABEL = { pending: 'pendente', sending: 'enviando', failed: 'falhou' };
const STATUS_VARIANT = { pending: 'secondary', sending: 'outline', failed: 'destructive' } as const;

export function QueueScreen({ facade, engine, sync }: { facade: ClinicalFacade; engine: SyncEngine; sync: SyncStatus }) {
  const outbox = useLive(facade.outbox, []);
  const medications = useLive(facade.medications, []);
  const encounters = useLive(facade.encounters, []);
  const failed = outbox.filter((o) => o.status === 'failed').length;

  return (
    <>
      <PageHeader
        title="Fila de sincronização"
        description="Registros gravados no dispositivo que ainda vão para o servidor, em ordem."
        actions={
          <>
            {failed > 0 && (
              <Button variant="outline" onClick={() => void facade.retryFailed()}>
                <RotateCcwIcon />
                Tentar falhos de novo
              </Button>
            )}
            <Button onClick={() => void engine.requestSync()} disabled={sync.running}>
              <RefreshCwIcon className={cn(sync.running && 'animate-spin')} />
              Sincronizar agora
            </Button>
          </>
        }
      />
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatCard label="Pendentes" value={outbox.length - failed} icon={CloudOffIcon} tone="warning" />
        <StatCard label="Falhos" value={failed} icon={AlertCircleIcon} tone="destructive" />
        <StatCard label="Medicamentos" value={medications.length} hint="no dispositivo" icon={PillIcon} />
        <StatCard label="Atendimentos" value={encounters.length} hint="no dispositivo" icon={ClipboardListIcon} tone="success" />
      </div>
      <Alert variant={sync.lastError ? 'destructive' : 'default'}>
        {sync.lastError ? <AlertCircleIcon /> : <CircleCheckIcon />}
        <AlertDescription>
          Último sync: {sync.lastSyncAt ? formatDateTime(sync.lastSyncAt) : 'nunca'}
          {sync.lastError && ` · ${sync.lastError}`}
        </AlertDescription>
      </Alert>
      <DataTable
        rows={outbox}
        rowKey={(o) => o.seq ?? o.entityId}
        empty="Nada pendente: tudo foi enviado ao servidor."
        columns={[
          { header: '#', cell: (o) => <span className="tabular-nums">{o.seq}</span> },
          { header: 'Registro', cell: (o) => ENTITY_LABEL[o.entity] },
          { header: 'Criado em', cell: (o) => formatDateTime(o.createdAt), className: 'whitespace-nowrap' },
          { header: 'Situação', cell: (o) => <Badge variant={STATUS_VARIANT[o.status]}>{STATUS_LABEL[o.status]}</Badge> },
          { header: 'Tentativas', cell: (o) => o.attempts, className: 'tabular-nums' },
          { header: 'Erro', cell: (o) => <span className="text-destructive">{o.lastError ?? ''}</span> },
        ]}
      />
      <div className="mt-2 space-y-1">
        <h2 className="text-lg font-semibold">Dados no dispositivo</h2>
        <p className="text-sm text-muted-foreground">
          {medications.length} medicamentos · {encounters.length} atendimentos
        </p>
      </div>
      <DataTable
        rows={encounters.slice(0, 20)}
        rowKey={(e) => e.id}
        empty="Nenhum atendimento no dispositivo."
        columns={[
          { header: 'Início', cell: (e) => formatDateTime(e.started_at), className: 'whitespace-nowrap' },
          { header: 'Paciente', cell: (e) => <span className="font-medium">{e.patient_name ?? 'paciente'}</span> },
          { header: 'Queixa', cell: (e) => e.chief_complaint },
          { header: 'Triagem', cell: (e) => <TriageBadge color={e.triage_color} /> },
        ]}
      />
    </>
  );
}
