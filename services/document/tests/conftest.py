import datetime as dt

import jwt
import pytest
from fastapi.testclient import TestClient

from app.audit.entry import AccessLogEntry
from app.config import Settings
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


@pytest.fixture
def client(sink: MemorySink) -> TestClient:
    app = create_app(Settings(jwt_secret=SECRET, database_url=None), sink=sink)
    return TestClient(app, raise_server_exceptions=False)
