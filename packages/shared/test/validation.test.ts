import { describe, expect, it } from 'vitest';
import { validateEncounter, validateMedicalRecord, validatePatient, type EncounterDraft } from '../src/validation.ts';

// As mesmas regras do clinical (domain/New*.java): o client recusa antes de gravar,
// para nada entrar na fila e ser negado no sync.

const today = new Date('2026-12-07T12:00:00');

describe('validatePatient', () => {
  it('pessoa válida não tem erros', () => {
    expect(validatePatient({ name: 'Maria', sex: 'female', cpf: '12345678901', email: 'm@x.com', birth_date: '1990-01-01' }, today)).toEqual({});
  });

  it('nome obrigatório e com no máximo 200 caracteres', () => {
    expect(validatePatient({ name: '  ' }, today)).toEqual({ name: 'Obrigatório.' });
    expect(validatePatient({ name: 'a'.repeat(201) }, today).name).toBe('Use no máximo 200 caracteres.');
  });

  it('nascimento no futuro, CPF, telefone e e-mail inválidos', () => {
    expect(
      validatePatient({ name: 'Maria', birth_date: '2026-12-08', cpf: '123', phone: '1'.repeat(31), email: 'sem-arroba' }, today),
    ).toEqual({
      birth_date: 'Não pode ser no futuro.',
      cpf: 'O CPF tem 11 dígitos.',
      phone: 'Use no máximo 30 caracteres.',
      email: 'E-mail inválido.',
    });
  });
});

describe('validateMedicalRecord', () => {
  it('pessoa obrigatória, tipo sanguíneo da lista e itens das listas', () => {
    expect(
      validateMedicalRecord({ patient_id: '', blood_type: 'Z+', allergies: ['a'.repeat(201)], comorbidities: Array(51).fill('x') }),
    ).toEqual({
      patient_id: 'Obrigatório.',
      blood_type: 'Tipo sanguíneo inválido.',
      'allergies[0]': 'Use no máximo 200 caracteres.',
      comorbidities: 'Use no máximo 50 itens.',
    });
  });
});

const encounter = (patch: Partial<EncounterDraft> = {}): EncounterDraft => ({
  patient_id: 'p1',
  started_at: '2026-12-07T15:00:00.000Z',
  chief_complaint: 'Dor torácica',
  triage_protocol: 'manchester',
  triage_color: 'orange',
  assessments: [],
  medication_administrations: [],
  ...patch,
});
const measured = { measured_at: '2026-12-07T15:00:00.000Z' };

describe('validateEncounter', () => {
  it('atendimento válido não tem erros', () => {
    expect(validateEncounter(encounter({ assessments: [{ ...measured, temperature: 36.5, spo2: 98 }] }))).toEqual({});
  });

  it('obrigatórios e tamanhos', () => {
    expect(
      validateEncounter(encounter({ patient_id: '', started_at: '', chief_complaint: ' ', location: 'x'.repeat(301), destination: 'x'.repeat(201) })),
    ).toEqual({
      patient_id: 'Obrigatório.',
      started_at: 'Obrigatório.',
      chief_complaint: 'Obrigatório.',
      location: 'Use no máximo 300 caracteres.',
      destination: 'Use no máximo 200 caracteres.',
    });
  });

  it('cor da triagem precisa existir no protocolo', () => {
    expect(validateEncounter(encounter({ triage_protocol: 'start', triage_color: 'orange' }))).toEqual({
      triage_color: 'Cor inválida para o protocolo START.',
    });
  });

  it('temperatura entre 25 e 45 °C, com uma casa decimal (o erro do sync)', () => {
    expect(validateEncounter(encounter({ assessments: [{ ...measured, temperature: 50 }] }))).toEqual({
      'assessments[0].temperature': 'Deve estar entre 25 e 45.',
    });
    expect(validateEncounter(encounter({ assessments: [{ ...measured, temperature: 36.55 }] }))).toEqual({
      'assessments[0].temperature': 'Use no máximo 1 casa decimal.',
    });
  });

  it('sinais vitais: faixas e números inteiros', () => {
    expect(
      validateEncounter(
        encounter({ assessments: [{ ...measured, systolic_bp: 301, diastolic_bp: -1, heart_rate: 80.5, respiratory_rate: 81, spo2: 101 }] }),
      ),
    ).toEqual({
      'assessments[0].systolic_bp': 'Deve estar entre 0 e 300.',
      'assessments[0].diastolic_bp': 'Deve estar entre 0 e 200.',
      'assessments[0].heart_rate': 'Deve ser um número inteiro.',
      'assessments[0].respiratory_rate': 'Deve estar entre 0 e 80.',
      'assessments[0].spo2': 'Deve estar entre 0 e 100.',
    });
  });

  it('Glasgow: os três juntos e cada um na sua faixa', () => {
    expect(validateEncounter(encounter({ assessments: [{ ...measured, glasgow_eye: 4, glasgow_verbal: 5 }] }))).toEqual({
      'assessments[0].glasgow': 'Preencha ocular, verbal e motora juntos.',
    });
    expect(validateEncounter(encounter({ assessments: [{ ...measured, glasgow_eye: 5, glasgow_verbal: 5, glasgow_motor: 6 }] }))).toEqual({
      'assessments[0].glasgow_eye': 'Deve estar entre 1 e 4.',
    });
  });

  it('avaliação sem nenhuma medida é recusada', () => {
    expect(validateEncounter(encounter({ assessments: [measured] }))).toEqual({
      'assessments[0]': 'Informe ao menos uma medida.',
    });
  });

  it('medicação: dose maior que zero, menor que 10.000.000 e com até 3 casas', () => {
    const med = { medication_id: 'm1', administered_at: measured.measured_at, dose_unit: 'mg' as const, route: 'oral' as const };
    expect(validateEncounter(encounter({ medication_administrations: [{ ...med, dose: 0 }] }))).toEqual({
      'medication_administrations[0].dose': 'Deve ser maior que zero.',
    });
    expect(validateEncounter(encounter({ medication_administrations: [{ ...med, dose: 10_000_000 }] }))).toEqual({
      'medication_administrations[0].dose': 'Deve ser menor que 10.000.000.',
    });
    expect(validateEncounter(encounter({ medication_administrations: [{ ...med, dose: 1.2345 }] }))).toEqual({
      'medication_administrations[0].dose': 'Use no máximo 3 casas decimais.',
    });
    expect(validateEncounter(encounter({ medication_administrations: [{ ...med, dose: Number.NaN }] }))).toEqual({
      'medication_administrations[0].dose': 'Obrigatório.',
    });
  });
});
