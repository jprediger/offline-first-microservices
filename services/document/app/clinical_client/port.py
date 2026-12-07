"""Porta do document para os dados clínicos de um atendimento.

O resto do serviço depende só destes tipos; o adapter HTTP (adapter.py) é quem
conhece o formato JSON do clinical. Nos testes entra um provedor em memória.
"""

import datetime as dt
from dataclasses import dataclass
from decimal import Decimal
from typing import Protocol
from uuid import UUID


@dataclass(frozen=True)
class RequestContext:
    """Repassado ao clinical: o mesmo JWT do profissional e o mesmo X-Request-ID."""

    token: str
    request_id: str | None


@dataclass(frozen=True)
class PatientInfo:
    id: UUID
    name: str | None
    birth_date: dt.date | None
    estimated_age: int | None
    sex: str | None
    cpf: str | None
    cns: str | None
    phone: str | None
    email: str | None
    emergency_contact_name: str | None
    emergency_contact_phone: str | None


@dataclass(frozen=True)
class MedicalHistory:
    blood_type: str | None
    allergies: tuple[str, ...]
    comorbidities: tuple[str, ...]
    continuous_medications: tuple[str, ...]
    notes: str | None


@dataclass(frozen=True)
class Assessment:
    measured_at: dt.datetime
    professional_id: str
    systolic_bp: int | None
    diastolic_bp: int | None
    heart_rate: int | None
    respiratory_rate: int | None
    spo2: int | None
    temperature: Decimal | None
    blood_glucose: int | None
    pain_score: int | None
    glasgow_eye: int | None
    glasgow_verbal: int | None
    glasgow_motor: int | None
    glasgow_total: int | None
    notes: str | None


@dataclass(frozen=True)
class MedicationGiven:
    medication_name: str
    administered_at: dt.datetime
    dose: Decimal | None
    dose_unit: str | None
    route: str | None
    professional_id: str
    notes: str | None


@dataclass(frozen=True)
class EncounterDetails:
    id: UUID
    patient: PatientInfo
    professional_id: str
    started_at: dt.datetime
    location: str | None
    latitude: Decimal | None
    longitude: Decimal | None
    chief_complaint: str | None
    triage_protocol: str | None
    triage_color: str | None
    destination: str | None
    notes: str | None
    corrects_id: UUID | None
    recorded_at: dt.datetime | None
    assessments: tuple[Assessment, ...]
    medications: tuple[MedicationGiven, ...]
    medical_record: MedicalHistory | None


class EncounterNotFound(Exception):
    """O clinical respondeu que o atendimento não existe (404)."""


class ClinicalUnavailable(Exception):
    """Clinical fora do ar, lento, recusou a chamada ou respondeu algo inesperado (503)."""


class EncounterProvider(Protocol):
    def get_details(self, encounter_id: UUID, ctx: RequestContext) -> EncounterDetails: ...
