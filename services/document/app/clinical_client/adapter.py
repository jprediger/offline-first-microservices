"""Adapter HTTP para o clinical: GET /interno/ficha/{id} na rede interna do compose.

A rota /interno não passa pelo gateway. O document repassa o JWT do profissional
(o clinical valida de novo) e o X-Request-ID, então as duas pontas gravam o mesmo
request_id no audit.access_log.
"""

import datetime as dt
import logging
from decimal import Decimal
from typing import Any
from uuid import UUID

import httpx

from app.clinical_client.port import (
    Assessment,
    ClinicalUnavailable,
    EncounterDetails,
    EncounterNotFound,
    MedicalHistory,
    MedicationGiven,
    PatientInfo,
    RequestContext,
)

log = logging.getLogger(__name__)


class HttpClinicalAdapter:
    def __init__(self, base_url: str, timeout: float = 3.0, transport: httpx.BaseTransport | None = None) -> None:
        self._client = httpx.Client(base_url=base_url.rstrip("/"), timeout=timeout, transport=transport)

    def get_details(self, encounter_id: UUID, ctx: RequestContext) -> EncounterDetails:
        headers = {"Authorization": f"Bearer {ctx.token}"}
        if ctx.request_id:
            headers["X-Request-ID"] = ctx.request_id
        try:
            res = self._client.get(f"/interno/ficha/{encounter_id}", headers=headers)
        except httpx.HTTPError as e:
            raise ClinicalUnavailable(f"clinical call failed: {e!r}") from e
        if res.status_code == 404:
            raise EncounterNotFound(str(encounter_id))
        if res.status_code != 200:
            raise ClinicalUnavailable(f"clinical answered {res.status_code}")
        try:
            return _details(res.json())
        except (ValueError, KeyError, TypeError, AttributeError, ArithmeticError) as e:
            raise ClinicalUnavailable(f"unexpected clinical response: {e!r}") from e

    def close(self) -> None:
        self._client.close()


def _details(body: dict[str, Any]) -> EncounterDetails:
    enc = body["encounter"]
    record = body.get("medical_record")
    return EncounterDetails(
        id=UUID(enc["id"]),
        patient=_patient(body["patient"]),
        professional_id=enc["professional_id"],
        started_at=_ts(enc["started_at"]),
        location=enc.get("location"),
        latitude=_dec(enc.get("latitude")),
        longitude=_dec(enc.get("longitude")),
        chief_complaint=enc.get("chief_complaint"),
        triage_protocol=enc.get("triage_protocol"),
        triage_color=enc.get("triage_color"),
        destination=enc.get("destination"),
        notes=enc.get("notes"),
        corrects_id=UUID(enc["corrects_id"]) if enc.get("corrects_id") else None,
        recorded_at=_ts(enc["recorded_at"]) if enc.get("recorded_at") else None,
        assessments=tuple(_assessment(a) for a in enc.get("assessments") or ()),
        medications=tuple(_medication(m) for m in enc.get("medication_administrations") or ()),
        medical_record=_record(record) if record else None,
    )


def _patient(p: dict[str, Any]) -> PatientInfo:
    return PatientInfo(
        id=UUID(p["id"]),
        name=p.get("name"),
        birth_date=dt.date.fromisoformat(p["birth_date"]) if p.get("birth_date") else None,
        estimated_age=p.get("estimated_age"),
        sex=p.get("sex"),
        cpf=p.get("cpf"),
        cns=p.get("cns"),
        phone=p.get("phone"),
        email=p.get("email"),
        emergency_contact_name=p.get("emergency_contact_name"),
        emergency_contact_phone=p.get("emergency_contact_phone"),
    )


def _assessment(a: dict[str, Any]) -> Assessment:
    return Assessment(
        measured_at=_ts(a["measured_at"]),
        professional_id=a["professional_id"],
        systolic_bp=a.get("systolic_bp"),
        diastolic_bp=a.get("diastolic_bp"),
        heart_rate=a.get("heart_rate"),
        respiratory_rate=a.get("respiratory_rate"),
        spo2=a.get("spo2"),
        temperature=_dec(a.get("temperature")),
        blood_glucose=a.get("blood_glucose"),
        pain_score=a.get("pain_score"),
        glasgow_eye=a.get("glasgow_eye"),
        glasgow_verbal=a.get("glasgow_verbal"),
        glasgow_motor=a.get("glasgow_motor"),
        glasgow_total=a.get("glasgow_total"),
        notes=a.get("notes"),
    )


def _medication(m: dict[str, Any]) -> MedicationGiven:
    return MedicationGiven(
        medication_name=m["medication_name"],
        administered_at=_ts(m["administered_at"]),
        dose=_dec(m.get("dose")),
        dose_unit=m.get("dose_unit"),
        route=m.get("route"),
        professional_id=m["professional_id"],
        notes=m.get("notes"),
    )


def _record(r: dict[str, Any]) -> MedicalHistory:
    return MedicalHistory(
        blood_type=r.get("blood_type"),
        allergies=tuple(r.get("allergies") or ()),
        comorbidities=tuple(r.get("comorbidities") or ()),
        continuous_medications=tuple(r.get("continuous_medications") or ()),
        notes=r.get("notes"),
    )


def _ts(value: str) -> dt.datetime:
    parsed = dt.datetime.fromisoformat(value)
    if parsed.tzinfo is None:
        raise ValueError(f"timestamp without offset: {value}")
    return parsed


def _dec(value: Any) -> Decimal | None:
    # str() antes: Decimal(36.8) traria o erro de ponto flutuante do JSON.
    return None if value is None else Decimal(str(value))
