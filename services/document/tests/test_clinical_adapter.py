"""Adapter HTTP do clinical (GET /interno/ficha/{id}) com httpx.MockTransport."""

import datetime as dt
import json
from decimal import Decimal
from uuid import UUID

import httpx
import pytest

from app.clinical_client.adapter import HttpClinicalAdapter
from app.clinical_client.port import ClinicalUnavailable, EncounterNotFound, RequestContext

ENCOUNTER = UUID("c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3001")
CTX = RequestContext(token="tok.en.jwt", request_id="req-42")

# Formato de EncounterReport no clinical (records em snake_case, nulos omitidos).
REPORT = {
    "encounter": {
        "id": str(ENCOUNTER),
        "patient_id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a1001",
        "patient_name": "Marcos Pereira",
        "professional_id": "RES0001",
        "started_at": "2026-12-07T13:00:00Z",
        "location": "BR-386, km 350",
        "latitude": -29.4671,
        "longitude": -51.9613,
        "chief_complaint": "Dor torácica",
        "triage_protocol": "manchester",
        "triage_color": "orange",
        "recorded_at": "2026-12-07T13:00:00Z",
        "received_at": "2026-12-07T13:10:00Z",
        "assessments": [
            {
                "id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a4001",
                "encounter_id": str(ENCOUNTER),
                "professional_id": "RES0001",
                "measured_at": "2026-12-07T13:02:00Z",
                "systolic_bp": 150,
                "spo2": 94,
                "temperature": 36.8,
                "glasgow_eye": 4,
                "glasgow_verbal": 4,
                "glasgow_motor": 6,
                "glasgow_total": 14,
                "recorded_at": "2026-12-07T13:02:00Z",
            }
        ],
        "medication_administrations": [
            {
                "id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a5001",
                "encounter_id": str(ENCOUNTER),
                "medication_id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a6001",
                "medication_name": "AAS 100 mg",
                "professional_id": "RES0001",
                "administered_at": "2026-12-07T13:05:00Z",
                "dose": 100,
                "dose_unit": "mg",
                "route": "oral",
                "recorded_at": "2026-12-07T13:05:00Z",
            }
        ],
    },
    "patient": {
        "id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a1001",
        "name": "Marcos Pereira",
        "birth_date": "1971-03-14",
        "sex": "male",
        "email": "marcos@example.com",
        "version": 3,
        "modified_at": "2026-12-01T10:00:00Z",
    },
    "medical_record": {
        "id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a2001",
        "patient_id": "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a1001",
        "blood_type": "AB-",
        "allergies": ["dipirona"],
        "comorbidities": [],
        "continuous_medications": ["losartana 50 mg"],
        "version": 1,
    },
}


def adapter(handler) -> HttpClinicalAdapter:
    return HttpClinicalAdapter("http://clinical:8080/", transport=httpx.MockTransport(handler))


def test_calls_internal_route_forwarding_token_and_request_id():
    seen: list[httpx.Request] = []

    def handler(req: httpx.Request) -> httpx.Response:
        seen.append(req)
        return httpx.Response(200, json=REPORT)

    adapter(handler).get_details(ENCOUNTER, CTX)

    [req] = seen
    assert req.method == "GET"
    assert str(req.url) == f"http://clinical:8080/interno/ficha/{ENCOUNTER}"
    assert req.headers["Authorization"] == "Bearer tok.en.jwt"
    assert req.headers["X-Request-ID"] == "req-42"


def test_maps_report_to_domain():
    d = adapter(lambda _: httpx.Response(200, json=REPORT)).get_details(ENCOUNTER, CTX)

    assert d.id == ENCOUNTER
    assert d.started_at == dt.datetime(2026, 12, 7, 13, 0, tzinfo=dt.UTC)
    assert d.triage_color == "orange" and d.destination is None
    assert d.latitude == Decimal("-29.4671")
    assert d.patient.name == "Marcos Pereira"
    assert d.patient.birth_date == dt.date(1971, 3, 14)
    assert d.patient.email == "marcos@example.com" and d.patient.cpf is None
    [a] = d.assessments
    assert (a.systolic_bp, a.diastolic_bp, a.glasgow_total) == (150, None, 14)
    assert a.temperature == Decimal("36.8")
    [m] = d.medications
    assert (m.medication_name, m.dose, m.dose_unit, m.route) == ("AAS 100 mg", Decimal("100"), "mg", "oral")
    assert d.medical_record.blood_type == "AB-"
    assert d.medical_record.allergies == ("dipirona",)


def test_medical_record_is_optional():
    report = {k: v for k, v in REPORT.items() if k != "medical_record"}
    d = adapter(lambda _: httpx.Response(200, json=report)).get_details(ENCOUNTER, CTX)
    assert d.medical_record is None


def test_404_is_encounter_not_found():
    with pytest.raises(EncounterNotFound):
        adapter(lambda _: httpx.Response(404, json={"error": "encounter not found"})).get_details(ENCOUNTER, CTX)


@pytest.mark.parametrize(
    "response",
    [
        httpx.Response(500, json={"error": "internal error"}),
        httpx.Response(401, json={"error": "invalid or expired token"}),
        httpx.Response(200, text="<html>"),
        httpx.Response(200, json={"encounter": {"id": "x"}}),
    ],
    ids=["500", "401", "not-json", "malformed"],
)
def test_other_failures_are_unavailable(response):
    with pytest.raises(ClinicalUnavailable):
        adapter(lambda _: response).get_details(ENCOUNTER, CTX)


def test_connection_error_is_unavailable():
    def handler(req):
        raise httpx.ConnectError("connection refused", request=req)

    with pytest.raises(ClinicalUnavailable):
        adapter(handler).get_details(ENCOUNTER, CTX)


def test_report_json_round_trips():
    # Garante que o fixture acima é JSON válido (sem Decimal/datetime crus).
    assert json.loads(json.dumps(REPORT))["patient"]["name"] == "Marcos Pereira"


@pytest.mark.parametrize(
    "body",
    [{"encounter": "x", "patient": {}}, {**REPORT, "patient": None}, [1, 2], {**REPORT, "medical_record": "AB-"}],
    ids=["encounter-str", "patient-null", "list", "record-str"],
)
def test_wrong_shapes_are_unavailable(body):
    with pytest.raises(ClinicalUnavailable):
        adapter(lambda _: httpx.Response(200, json=body)).get_details(ENCOUNTER, CTX)
