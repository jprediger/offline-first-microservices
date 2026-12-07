import type {
  NewAssessment,
  NewEncounter,
  NewMedicalRecord,
  NewMedicationAdministration,
  NewPatient,
  TriageProtocol,
} from './types.ts';

// Validação no client com as MESMAS regras do clinical (services/clinical/.../domain/New*.java e Checks.java).
// O client offline grava e enfileira; se o servidor negar no sync, o erro fica escondido na fila.
// Por isso a fachada recusa antes de gravar. Mudou uma regra no clinical? Mude aqui também.
//
// Os erros usam o caminho do campo no JSON, como o servidor ("assessments[0].temperature"),
// com a mensagem em português para a tela.

export type FieldErrors = Record<string, string>;

/** Dados que o servidor recusaria: nada foi gravado nem enfileirado. */
export class ValidationError extends Error {
  constructor(public readonly errors: FieldErrors) {
    super(`Dados inválidos: ${Object.entries(errors).map(([field, msg]) => `${field}: ${msg}`).join('; ')}`);
    this.name = 'ValidationError';
  }
}

export type PatientDraft = Omit<NewPatient, 'id'>;
export type MedicalRecordDraft = Omit<NewMedicalRecord, 'id'>;
export type EncounterDraft = Omit<NewEncounter, 'id' | 'recorded_at' | 'assessments' | 'medication_administrations'> & {
  assessments: Omit<NewAssessment, 'id'>[];
  medication_administrations: Omit<NewMedicationAdministration, 'id' | 'medication_name'>[];
};

const MAX_TEXT = 2000;
const MAX_LIST = 50;
const MAX_DOSE = 10_000_000;

const SEX = ['male', 'female', 'unknown'];
const BLOOD_TYPES = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];
const TRIAGE_COLORS: Record<TriageProtocol, string[]> = {
  manchester: ['red', 'orange', 'yellow', 'green', 'blue'],
  start: ['red', 'yellow', 'green', 'black'],
};
const PROTOCOL_NAME: Record<TriageProtocol, string> = { manchester: 'Manchester', start: 'START' };
const DOSE_UNITS = ['mg', 'mcg', 'g', 'mL', 'IU', 'drops', 'puffs'];
const ROUTES = [
  'intravenous', 'intramuscular', 'subcutaneous', 'oral', 'sublingual',
  'intraosseous', 'inhalation', 'intranasal', 'topical', 'rectal',
];
const CPF = /^\d{11}$/;
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** Casas decimais do número como foi digitado (36.55 → 2; 1e-7 → 7). */
function decimals(n: number): number {
  const [mantissa, exponent] = String(n).split('e');
  const fraction = mantissa.split('.')[1]?.length ?? 0;
  return Math.max(0, fraction - Number(exponent ?? 0));
}

/** Acumula os erros; o primeiro erro de cada campo vale (como na tela, uma mensagem por campo). */
class Checks {
  constructor(
    readonly errors: FieldErrors = {},
    private readonly prefix = '',
  ) {}

  /** Checks de um objeto aninhado: mesma lista de erros, com o prefixo no caminho. */
  nested(path: string): Checks {
    return new Checks(this.errors, this.path(path));
  }

  add(field: string, message: string): void {
    const key = this.path(field);
    this.errors[key] ??= message;
  }

  /** Texto obrigatório (espaços nas pontas não contam, como no servidor) e tamanho máximo. */
  text(field: string, value: string | null | undefined, max: number, required = false): void {
    const clean = value?.trim() ?? '';
    if (!clean) {
      if (required) this.add(field, 'Obrigatório.');
    } else if (clean.length > max) {
      this.add(field, `Use no máximo ${max} caracteres.`);
    }
  }

  required(field: string, value: unknown): boolean {
    const missing = value === undefined || value === null || (typeof value === 'string' && !value.trim());
    if (missing) this.add(field, 'Obrigatório.');
    return !missing;
  }

  dateTime(field: string, value: string | undefined): void {
    if (this.required(field, value) && Number.isNaN(Date.parse(value!))) this.add(field, 'Data e hora inválidas.');
  }

  /** Número opcional: inteiro (colunas integer) ou com casas limitadas (numeric), dentro da faixa. */
  number(field: string, value: number | undefined, min: number, max: number, scale = 0): void {
    if (value === undefined || value === null) return;
    if (Number.isNaN(value)) return this.add(field, 'Número inválido.');
    if (scale === 0 && !Number.isInteger(value)) return this.add(field, 'Deve ser um número inteiro.');
    if (value < min || value > max) return this.add(field, `Deve estar entre ${min} e ${max}.`);
    if (scale > 0 && decimals(value) > scale) {
      this.add(field, `Use no máximo ${scale} ${scale === 1 ? 'casa decimal' : 'casas decimais'}.`);
    }
  }

  oneOf(field: string, value: string | undefined, allowed: string[], message: string): void {
    if (value && !allowed.includes(value)) this.add(field, message);
  }

  textList(field: string, values: string[] | undefined, maxItem: number): void {
    if (!values) return;
    if (values.length > MAX_LIST) return this.add(field, `Use no máximo ${MAX_LIST} itens.`);
    values.forEach((item, i) => this.text(`${field}[${i}]`, item, maxItem, true));
  }

  private path(field: string): string {
    if (!this.prefix) return field;
    return field ? `${this.prefix}.${field}` : this.prefix;
  }
}

const localDate = (d: Date) =>
  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

/** Regras de `POST /pessoa` (NewPatient.java). */
export function validatePatient(p: PatientDraft, today: Date = new Date()): FieldErrors {
  const c = new Checks();
  c.text('name', p.name, 200, true);
  if (p.birth_date && p.birth_date > localDate(today)) c.add('birth_date', 'Não pode ser no futuro.');
  c.number('estimated_age', p.estimated_age, 0, 130);
  c.oneOf('sex', p.sex, SEX, 'Sexo inválido.');
  if (p.cpf?.trim() && !CPF.test(p.cpf.trim())) c.add('cpf', 'O CPF tem 11 dígitos.');
  c.text('phone', p.phone, 30);
  c.text('email', p.email, 254);
  if (p.email?.trim() && !EMAIL.test(p.email.trim())) c.add('email', 'E-mail inválido.');
  return c.errors;
}

/** Regras de `POST /prontuario` (NewMedicalRecord.java). */
export function validateMedicalRecord(r: MedicalRecordDraft): FieldErrors {
  const c = new Checks();
  c.required('patient_id', r.patient_id);
  c.oneOf('blood_type', r.blood_type, BLOOD_TYPES, 'Tipo sanguíneo inválido.');
  c.textList('allergies', r.allergies, 200);
  c.textList('comorbidities', r.comorbidities, 200);
  c.textList('continuous_medications', r.continuous_medications, 200);
  c.text('notes', r.notes, MAX_TEXT);
  return c.errors;
}

/** Regras de `POST /atendimento` (NewEncounter, NewAssessment e NewMedicationAdministration.java). */
export function validateEncounter(e: EncounterDraft): FieldErrors {
  const c = new Checks();
  c.required('patient_id', e.patient_id);
  c.dateTime('started_at', e.started_at);
  c.text('location', e.location, 300);
  c.text('chief_complaint', e.chief_complaint, 500, true);
  validateTriage(c, e.triage_protocol, e.triage_color);
  c.text('destination', e.destination, 200);
  c.text('notes', e.notes, MAX_TEXT);

  if (e.assessments.length > MAX_LIST) c.add('assessments', `Use no máximo ${MAX_LIST} avaliações.`);
  e.assessments.forEach((a, i) => validateAssessment(c.nested(`assessments[${i}]`), a));
  if (e.medication_administrations.length > MAX_LIST) {
    c.add('medication_administrations', `Use no máximo ${MAX_LIST} medicações.`);
  }
  e.medication_administrations.forEach((m, i) => validateMedication(c.nested(`medication_administrations[${i}]`), m));
  return c.errors;
}

function validateTriage(c: Checks, protocol: string | undefined, color: string | undefined): void {
  const hasProtocol = c.required('triage_protocol', protocol);
  const hasColor = c.required('triage_color', color);
  if (!hasProtocol || !hasColor) return;
  const colors = TRIAGE_COLORS[protocol as TriageProtocol];
  if (!colors) c.add('triage_protocol', 'Protocolo inválido.');
  else if (!colors.includes(color!)) c.add('triage_color', `Cor inválida para o protocolo ${PROTOCOL_NAME[protocol as TriageProtocol]}.`);
}

function validateAssessment(c: Checks, a: Omit<NewAssessment, 'id'>): void {
  c.dateTime('measured_at', a.measured_at);
  c.number('systolic_bp', a.systolic_bp, 0, 300);
  c.number('diastolic_bp', a.diastolic_bp, 0, 200);
  c.number('heart_rate', a.heart_rate, 0, 300);
  c.number('respiratory_rate', a.respiratory_rate, 0, 80);
  c.number('spo2', a.spo2, 0, 100);
  c.number('temperature', a.temperature, 25, 45, 1); // numeric(4,1)

  const glasgow = [a.glasgow_eye, a.glasgow_verbal, a.glasgow_motor].filter((v) => v !== undefined && v !== null);
  if (glasgow.length !== 0 && glasgow.length !== 3) c.add('glasgow', 'Preencha ocular, verbal e motora juntos.');
  c.number('glasgow_eye', a.glasgow_eye, 1, 4);
  c.number('glasgow_verbal', a.glasgow_verbal, 1, 5);
  c.number('glasgow_motor', a.glasgow_motor, 1, 6);

  const measurements = [a.systolic_bp, a.diastolic_bp, a.heart_rate, a.respiratory_rate, a.spo2, a.temperature, a.glasgow_eye];
  if (measurements.every((v) => v === undefined || v === null)) c.add('', 'Informe ao menos uma medida.');
  c.text('notes', a.notes, MAX_TEXT);
}

function validateMedication(c: Checks, m: Omit<NewMedicationAdministration, 'id' | 'medication_name'>): void {
  c.required('medication_id', m.medication_id);
  c.dateTime('administered_at', m.administered_at);
  if (m.dose === undefined || m.dose === null || Number.isNaN(m.dose)) c.add('dose', 'Obrigatório.');
  else if (m.dose <= 0) c.add('dose', 'Deve ser maior que zero.');
  else if (m.dose >= MAX_DOSE) c.add('dose', 'Deve ser menor que 10.000.000.');
  else if (decimals(m.dose) > 3) c.add('dose', 'Use no máximo 3 casas decimais.'); // numeric(10,3)
  if (c.required('dose_unit', m.dose_unit)) c.oneOf('dose_unit', m.dose_unit, DOSE_UNITS, 'Unidade inválida.');
  if (c.required('route', m.route)) c.oneOf('route', m.route, ROUTES, 'Via inválida.');
  c.text('notes', m.notes, MAX_TEXT);
}
