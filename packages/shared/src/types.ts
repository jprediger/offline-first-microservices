// Tipos do domínio, no formato JSON da API (snake_case), conforme o OpenAPI de cada serviço.

export type ServiceName = 'auth' | 'clinical' | 'document';

export interface HealthResponse {
  status: 'ok';
  service: ServiceName;
}

export type Role = 'physician' | 'nurse' | 'rescuer' | 'admin';
export type RegistrationType = 'crm' | 'coren' | 'rescuer' | 'staff';

export interface LoginProfessional {
  id: string;
  registration: string;
  registration_type: RegistrationType;
  name: string;
  role: Role;
}

export interface Professional extends LoginProfessional {
  email: string | null;
  active: boolean;
}

export type Route =
  | 'intravenous' | 'intramuscular' | 'subcutaneous' | 'oral' | 'sublingual'
  | 'intraosseous' | 'inhalation' | 'intranasal' | 'topical' | 'rectal';
export type DoseUnit = 'mg' | 'mcg' | 'g' | 'mL' | 'IU' | 'drops' | 'puffs';
export type Sex = 'male' | 'female' | 'unknown';
export type TriageProtocol = 'manchester' | 'start';
export type TriageColor = 'red' | 'orange' | 'yellow' | 'green' | 'blue' | 'black';

export interface Medication {
  id: string;
  name: string;
  active_ingredient: string | null;
  presentation: string | null;
  default_route: Route | null;
}

/** Corpo de `POST /pessoa`. O `id` é gerado no client (reenvio → 409). */
export interface NewPatient {
  id: string;
  name: string;
  birth_date?: string;
  estimated_age?: number;
  sex?: Sex;
  cpf?: string;
  phone?: string;
  email?: string;
}

/** Corpo de `POST /prontuario`. */
export interface NewMedicalRecord {
  id: string;
  patient_id: string;
  blood_type?: string;
  allergies?: string[];
  comorbidities?: string[];
  continuous_medications?: string[];
  notes?: string;
}

export interface MedicalRecord extends NewMedicalRecord {
  created_at?: string;
  created_by?: string;
  patient?: { id: string; name: string; birth_date: string | null; estimated_age: number | null; sex: Sex };
}

export interface NewAssessment {
  id: string;
  measured_at: string;
  systolic_bp?: number;
  diastolic_bp?: number;
  heart_rate?: number;
  respiratory_rate?: number;
  spo2?: number;
  temperature?: number;
  glasgow_eye?: number;
  glasgow_verbal?: number;
  glasgow_motor?: number;
  glasgow_total?: number;
  notes?: string;
}

export interface NewMedicationAdministration {
  id: string;
  medication_id: string;
  medication_name?: string;
  administered_at: string;
  dose: number;
  dose_unit: DoseUnit;
  route: Route;
  notes?: string;
}

/** Corpo de `POST /atendimento` (avaliações e medicações vão juntas). */
export interface NewEncounter {
  id: string;
  patient_id: string;
  started_at: string;
  recorded_at: string;
  location?: string;
  chief_complaint: string;
  triage_protocol: TriageProtocol;
  triage_color: TriageColor;
  destination?: string;
  notes?: string;
  assessments: NewAssessment[];
  medication_administrations: NewMedicationAdministration[];
}

export interface Encounter extends NewEncounter {
  patient_name?: string;
  professional_id?: string;
  received_at?: string;
}

export interface EmailSent {
  status: 'sent';
  to: string;
}

/** Uma linha de `audit.access_log` (`GET /log`). */
export interface AccessLog {
  id: number;
  timestamp: string;
  service: ServiceName;
  source: 'server' | 'client';
  ip: string | null;
  professional_id: string | null;
  method: string;
  route: string;
  status: number | null;
  duration_ms: number | null;
  request_id: string | null;
  received_at: string;
}

export interface AccessLogPage {
  items: AccessLog[];
  limit: number;
  offset: number;
}

export interface AccessLogFilter {
  service?: ServiceName;
  source?: 'server' | 'client';
  professional_id?: string;
  limit?: number;
  offset?: number;
}
