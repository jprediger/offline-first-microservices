import type { DoseUnit, Role, Route, Sex, TriageColor, TriageProtocol } from '@medicalfield/shared';

// Rótulos em português dos valores da API (que vêm em inglês), usados pelos dois apps.

export const TRIAGE_LABEL: Record<TriageColor, string> = {
  red: 'Vermelho',
  orange: 'Laranja',
  yellow: 'Amarelo',
  green: 'Verde',
  blue: 'Azul',
  black: 'Preto',
};

export const PROTOCOL_LABEL: Record<TriageProtocol, string> = { manchester: 'Manchester', start: 'START' };

/** Cores válidas em cada protocolo, na ordem de gravidade. */
export const TRIAGE_COLORS: Record<TriageProtocol, TriageColor[]> = {
  manchester: ['red', 'orange', 'yellow', 'green', 'blue'],
  start: ['red', 'yellow', 'green', 'black'],
};

export const ROLE_LABEL: Record<Role, string> = {
  physician: 'Médico(a)',
  nurse: 'Enfermeiro(a)',
  rescuer: 'Socorrista',
  admin: 'Administrador(a)',
};

export const ROUTE_LABEL: Record<Route, string> = {
  oral: 'Oral',
  intravenous: 'Intravenosa',
  intramuscular: 'Intramuscular',
  subcutaneous: 'Subcutânea',
  sublingual: 'Sublingual',
  intraosseous: 'Intraóssea',
  inhalation: 'Inalatória',
  intranasal: 'Intranasal',
  topical: 'Tópica',
  rectal: 'Retal',
};

export const SEX_LABEL: Record<Sex, string> = { unknown: 'Não informado', female: 'Feminino', male: 'Masculino' };

export const DOSE_UNITS: DoseUnit[] = ['mg', 'mcg', 'g', 'mL', 'IU', 'drops', 'puffs'];

export const BLOOD_TYPES = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];

/** Data e hora no formato brasileiro; vazio quando não há valor. */
export const formatDateTime = (iso: string | null | undefined) => (iso ? new Date(iso).toLocaleString('pt-BR') : '');
