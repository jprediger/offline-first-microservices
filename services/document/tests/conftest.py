import datetime as dt
from decimal import Decimal
from uuid import UUID

import jwt
import pytest
from fastapi.testclient import TestClient

from app.audit.entry import AccessLogEntry
from app.clinical_client.port import (
    Assessment,
    EncounterDetails,
    EncounterNotFound,
    MedicalHistory,
    MedicationGiven,
    PatientInfo,
    RequestContext,
)
from app.config import Settings
from app.mail.sender import Attachment
from app.main import create_app

SECRET = "0123456789abcdef0123456789abcdef"

# Emitido pelo token.Manager do auth (Go) com SECRET, válido até 2099.
# Teste de contrato entre linguagens: se o formato do Go mudar, este token para de valer.
ISSUED_BY_GO = (
    "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoicGh5c2ljaWFuIiwibmFtZSI6IkRyYS4gSGVsZW5hIE1hcnRpbnMiLCJyZWdpc3RyYXRpb25fdHlwZSI6ImNybSIsImlzcyI6Im1lZGljYWxmaWVsZC1hdXRoIiwic3ViIjoiQ1JNMTIzNDUiLCJleHAiOjQwNzA5MDg4MDAsImlhdCI6MTc2NzIyNTYwMH0"
    ".4vNnm8rFPcW6dGO2FaGhx-mHPeOdtrPjI_s350gNfZM"
)


def make_token(secret: str = SECRET, algorithm: str = "HS256", **overrides) -> str:
    now = dt.datetime.now(dt.UTC)
    claims = {
        "sub": "COREN54321",
        "role": "nurse",
        "name": "Enf. Rafael Costa",
        "registration_type": "coren",
        "iss": "medicalfield-auth",
        "iat": now,
        "exp": now + dt.timedelta(hours=1),
    }
    claims.update(overrides)
    claims = {k: v for k, v in claims.items() if v is not None}
    return jwt.encode(claims, secret, algorithm=algorithm)


class MemorySink:
    def __init__(self) -> None:
        self.entries: list[AccessLogEntry] = []

    def write(self, entry: AccessLogEntry) -> None:
        self.entries.append(entry)


@pytest.fixture
def sink() -> MemorySink:
    return MemorySink()


ENCOUNTER_ID = UUID("c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3001")
T0 = dt.datetime(2026, 12, 7, 13, 0, tzinfo=dt.UTC)


def sample_details(email: str | None = "marcos@example.com", with_record: bool = True) -> EncounterDetails:
    return EncounterDetails(
        id=ENCOUNTER_ID,
        patient=PatientInfo(
            id=UUID("c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a1001"),
            name="Marcos Pereira",
            birth_date=dt.date(1971, 3, 14),
            estimated_age=None,
            sex="male",
            cpf="52998224725",
            cns=None,
            phone="51999990001",
            email=email,
            emergency_contact_name="Lúcia Pereira",
            emergency_contact_phone="51999990002",
        ),
        professional_id="RES0001",
        started_at=T0,
        location="BR-386, km 350",
        latitude=Decimal("-29.4671"),
        longitude=Decimal("-51.9613"),
        chief_complaint="Dor torácica",
        triage_protocol="manchester",
        triage_color="orange",
        destination="Hospital Bruno Born",
        notes=None,
        corrects_id=None,
        recorded_at=T0,
        assessments=(
            Assessment(
                measured_at=T0 + dt.timedelta(minutes=2), professional_id="RES0001", systolic_bp=150,
                diastolic_bp=95, heart_rate=110, respiratory_rate=22, spo2=94, temperature=Decimal("36.8"),
                blood_glucose=140, pain_score=7, glasgow_eye=4, glasgow_verbal=5, glasgow_motor=6,
                glasgow_total=15, notes=None,
            ),
        ),
        medications=(
            MedicationGiven(
                medication_name="AAS 100 mg", administered_at=T0 + dt.timedelta(minutes=5), dose=Decimal("100"),
                dose_unit="mg", route="oral", professional_id="RES0001", notes=None,
            ),
        ),
        medical_record=MedicalHistory(
            blood_type="O+", allergies=("dipirona",), comorbidities=("hipertensão arterial",),
            continuous_medications=("losartana 50 mg",), notes=None,
        ) if with_record else None,
    )


class FakeEncounters:
    """EncounterProvider em memória: guarda as chamadas para conferir o contexto repassado."""

    def __init__(self) -> None:
        self.details: dict[UUID, EncounterDetails] = {}
        self.error: Exception | None = None
        self.calls: list[tuple[UUID, RequestContext]] = []

    def get_details(self, encounter_id: UUID, ctx: RequestContext) -> EncounterDetails:
        self.calls.append((encounter_id, ctx))
        if self.error is not None:
            raise self.error
        if encounter_id not in self.details:
            raise EncounterNotFound(str(encounter_id))
        return self.details[encounter_id]


class FakeMailer:
    def __init__(self) -> None:
        self.sent: list[dict] = []
        self.error: Exception | None = None

    def send(self, to: str, subject: str, body: str, attachment: Attachment) -> None:
        if self.error is not None:
            raise self.error
        self.sent.append({"to": to, "subject": subject, "body": body, "attachment": attachment})


class MemoryLogStore:
    """ClientLogStore em memória, idempotente pelo request_id como o do Postgres."""

    def __init__(self) -> None:
        self.entries: list[AccessLogEntry] = []
        self.error: Exception | None = None
        self.searches: list[dict] = []

    def search(self, service, source, professional_id, limit, offset) -> list[dict]:
        self.searches.append(
            {"service": service, "source": source, "professional_id": professional_id, "limit": limit, "offset": offset}
        )
        if self.error is not None:
            raise self.error
        rows = [
            {**e.to_contract(), "timestamp": e.timestamp, "id": i + 1, "received_at": e.timestamp}
            for i, e in enumerate(self.entries)
            if (service is None or e.service == service)
            and (source is None or e.source == source)
            and (professional_id is None or e.professional_id == professional_id)
        ]
        rows.sort(key=lambda r: r["timestamp"], reverse=True)
        return rows[offset : offset + limit]

    def save(self, entries: list[AccessLogEntry]) -> set[str]:
        if self.error is not None:
            raise self.error
        seen = {e.request_id for e in self.entries}
        inserted: set[str] = set()
        for e in entries:
            if e.request_id not in seen:
                self.entries.append(e)
                seen.add(e.request_id)
                inserted.add(e.request_id)
        return inserted


@pytest.fixture
def encounters() -> FakeEncounters:
    return FakeEncounters()


@pytest.fixture
def mailer() -> FakeMailer:
    return FakeMailer()


@pytest.fixture
def log_store() -> MemoryLogStore:
    return MemoryLogStore()


@pytest.fixture
def client(sink: MemorySink, encounters: FakeEncounters, mailer: FakeMailer, log_store: MemoryLogStore) -> TestClient:
    app = create_app(
        Settings(jwt_secret=SECRET, database_url=None),
        sink=sink,
        encounters=encounters,
        mailer=mailer,
        log_store=log_store,
    )
    return TestClient(app, raise_server_exceptions=False)
