"""Rotas do E7: PDF, e-mail e logs offline, com o clinical, o SMTP e o banco falsos."""

import io

import pytest
from pypdf import PdfReader

from app.clinical_client.port import ClinicalUnavailable
from app.mail.sender import MailUnavailable
from tests.conftest import ENCOUNTER_ID, ISSUED_BY_GO, sample_details

AUTH = {"Authorization": f"Bearer {ISSUED_BY_GO}", "X-Request-ID": "gw-req-7"}


@pytest.fixture
def known(encounters):
    encounters.details[ENCOUNTER_ID] = sample_details()
    return encounters


# --- GET /ficha/{id}/pdf ---------------------------------------------------------


def test_pdf_is_downloaded(client, known):
    res = client.get(f"/ficha/{ENCOUNTER_ID}/pdf", headers=AUTH)

    assert res.status_code == 200
    assert res.headers["content-type"] == "application/pdf"
    assert res.headers["content-disposition"] == f'attachment; filename="ficha-{ENCOUNTER_ID}.pdf"'
    assert "Marcos Pereira" in PdfReader(io.BytesIO(res.content)).pages[0].extract_text()


def test_pdf_forwards_token_and_request_id_to_clinical(client, known):
    client.get(f"/ficha/{ENCOUNTER_ID}/pdf", headers=AUTH)
    [(encounter_id, ctx)] = known.calls
    assert encounter_id == ENCOUNTER_ID
    assert ctx.token == ISSUED_BY_GO
    assert ctx.request_id == "gw-req-7"


def test_pdf_of_unknown_encounter_is_404(client):
    res = client.get(f"/ficha/{ENCOUNTER_ID}/pdf", headers=AUTH)
    assert res.status_code == 404
    assert res.json() == {"error": "encounter not found"}


def test_pdf_with_clinical_down_is_503(client, encounters):
    encounters.error = ClinicalUnavailable("connection refused")
    res = client.get(f"/ficha/{ENCOUNTER_ID}/pdf", headers=AUTH)
    assert res.status_code == 503
    assert res.json() == {"error": "clinical service unavailable"}


# --- POST /ficha/{id}/email ------------------------------------------------------


def test_email_goes_to_patient_by_default(client, known, mailer):
    res = client.post(f"/ficha/{ENCOUNTER_ID}/email", headers=AUTH)

    assert res.status_code == 200
    assert res.json() == {"status": "sent", "to": "marcos@example.com"}
    [sent] = mailer.sent
    assert sent["to"] == "marcos@example.com"
    assert "Marcos Pereira" in sent["body"]
    assert sent["attachment"].filename == f"ficha-{ENCOUNTER_ID}.pdf"
    assert sent["attachment"].content.startswith(b"%PDF")


def test_email_to_another_address(client, known, mailer):
    res = client.post(f"/ficha/{ENCOUNTER_ID}/email", headers=AUTH, json={"to": "familia@example.com"})
    assert res.status_code == 200
    assert res.json() == {"status": "sent", "to": "familia@example.com"}
    assert mailer.sent[0]["to"] == "familia@example.com"


def test_email_without_any_address_is_400(client, encounters, mailer):
    encounters.details[ENCOUNTER_ID] = sample_details(email=None)
    res = client.post(f"/ficha/{ENCOUNTER_ID}/email", headers=AUTH, json={})
    assert res.status_code == 400
    assert res.json() == {"error": "patient has no email; inform 'to'"}
    assert mailer.sent == []


@pytest.mark.parametrize("to", ["nao-e-email", "a@b", "x" * 300 + "@example.com", "a@example.com\nBcc: b@x.com"])
def test_email_with_invalid_address_is_400(client, known, mailer, to):
    res = client.post(f"/ficha/{ENCOUNTER_ID}/email", headers=AUTH, json={"to": to})
    assert res.status_code == 400
    assert res.json()["error"] == "invalid request"
    assert mailer.sent == []


def test_email_with_smtp_down_is_503(client, known, mailer):
    mailer.error = MailUnavailable("connection refused")
    res = client.post(f"/ficha/{ENCOUNTER_ID}/email", headers=AUTH)
    assert res.status_code == 503
    assert res.json() == {"error": "mail service unavailable"}


# --- POST /log -------------------------------------------------------------------


def entry(**overrides) -> dict:
    e = {
        "timestamp": "2026-12-07T13:00:00.250Z",
        "service": "clinical",
        "method": "POST",
        "route": "/atendimento",
        "status": None,
        "duration_ms": None,
        "request_id": "client-req-1",
    }
    e.update(overrides)
    return e


def test_client_logs_are_stored_with_source_client(client, log_store, sink):
    res = client.post(
        "/log",
        headers={**AUTH, "X-Real-IP": "10.0.0.15"},
        json={"entries": [entry(), entry(request_id="client-req-2", method="GET", route="/paciente?q=ana", status=200, duration_ms=12)]},
    )

    assert res.status_code == 200
    assert res.json() == {"received": 2, "inserted": 2, "duplicates": 0}
    first, second = log_store.entries
    assert (first.source, first.service, first.professional_id, first.ip) == ("client", "clinical", "CRM12345", "10.0.0.15")
    assert (first.status, first.duration_ms) == (None, None)
    assert first.timestamp.isoformat() == "2026-12-07T13:00:00.250000+00:00"
    assert second.route == "/paciente"  # query string nunca entra no log (LGPD)
    # A própria requisição POST /log continua no log do servidor.
    assert [e.route for e in sink.entries] == ["/log"]


def test_resent_logs_are_duplicates(client, log_store):
    client.post("/log", headers=AUTH, json={"entries": [entry()]})
    res = client.post("/log", headers=AUTH, json={"entries": [entry(), entry(request_id="client-req-3")]})
    assert res.json() == {"received": 2, "inserted": 1, "duplicates": 1}
    assert len(log_store.entries) == 2


@pytest.mark.parametrize(
    "bad",
    [
        {"service": "billing"},
        {"method": "get"},
        {"method": "DROP TABLE x"},
        {"route": "atendimento"},
        {"status": 99},
        {"duration_ms": -1},
        {"request_id": "tem espaço"},
        {"request_id": None},
        {"timestamp": "2026-12-07T13:00:00"},  # sem fuso
        {"source": "server"},  # campo que o client não escolhe
        {"professional_id": "CRM99999"},
    ],
    ids=lambda b: next(iter(b)),
)
def test_invalid_log_entry_is_400(client, log_store, bad):
    res = client.post("/log", headers=AUTH, json={"entries": [entry(**bad)]})
    assert res.status_code == 400
    assert res.json()["error"] == "invalid request"
    assert log_store.entries == []


def test_empty_and_oversized_batches_are_400(client):
    assert client.post("/log", headers=AUTH, json={"entries": []}).status_code == 400
    many = [entry(request_id=f"r-{i}") for i in range(1001)]
    assert client.post("/log", headers=AUTH, json={"entries": many}).status_code == 400


def test_log_store_down_is_503(client, log_store):
    log_store.error = RuntimeError("db down")
    res = client.post("/log", headers=AUTH, json={"entries": [entry()]})
    assert res.status_code == 503
    assert res.json() == {"error": "log storage unavailable"}


def test_log_without_token_is_401(client, log_store):
    assert client.post("/log", json={"entries": [entry()]}).status_code == 401
    assert log_store.entries == []


def test_email_with_invalid_patient_address_is_400(client, encounters, mailer):
    encounters.details[ENCOUNTER_ID] = sample_details(email="marcos@")
    res = client.post(f"/ficha/{ENCOUNTER_ID}/email", headers=AUTH)
    assert res.status_code == 400
    assert res.json() == {"error": "patient email is invalid; inform 'to'"}
    assert mailer.sent == []


def test_only_new_client_logs_are_echoed(client, log_store):
    echoed = []
    client.app.state.client_echo = type("Echo", (), {"write": lambda self, e: echoed.append(e.request_id)})()
    client.post("/log", headers=AUTH, json={"entries": [entry()]})
    client.post("/log", headers=AUTH, json={"entries": [entry(), entry(request_id="client-req-9")]})
    assert echoed == ["client-req-1", "client-req-9"]


# --- GET /log (tela de auditoria do portal) ----------------------------------------


def _seed_logs(client) -> None:
    client.post(
        "/log",
        headers=AUTH,
        json={
            "entries": [
                entry(request_id="a-1", timestamp="2026-12-07T13:00:00Z", service="clinical"),
                entry(request_id="a-2", timestamp="2026-12-07T13:01:00Z", service="document", status=200),
                entry(request_id="a-3", timestamp="2026-12-07T13:02:00Z", service="clinical", status=201),
            ]
        },
    )


def test_access_logs_are_listed_newest_first(client, log_store):
    _seed_logs(client)
    res = client.get("/log", headers=AUTH)

    assert res.status_code == 200
    body = res.json()
    assert [i["request_id"] for i in body["items"]] == ["a-3", "a-2", "a-1"]
    assert (body["limit"], body["offset"]) == (50, 0)
    first = body["items"][0]
    assert first["source"] == "client" and first["professional_id"] == "CRM12345"
    assert {"id", "timestamp", "service", "method", "route", "status", "duration_ms", "ip", "received_at"} <= set(first)


def test_access_logs_are_filtered_and_paginated(client, log_store):
    _seed_logs(client)
    res = client.get("/log?service=clinical&limit=1&offset=1", headers=AUTH)
    assert [i["request_id"] for i in res.json()["items"]] == ["a-1"]
    assert log_store.searches[-1] == {
        "service": "clinical", "source": None, "professional_id": None, "limit": 1, "offset": 1
    }


@pytest.mark.parametrize("query", ["limit=0", "limit=501", "offset=-1", "service=billing", "source=x"])
def test_invalid_access_log_query_is_400(client, query):
    res = client.get(f"/log?{query}", headers=AUTH)
    assert res.status_code == 400
    assert res.json()["error"] == "invalid request"


def test_access_logs_without_token_is_401(client):
    assert client.get("/log").status_code == 401


def test_access_logs_store_down_is_503(client, log_store):
    log_store.error = RuntimeError("db down")
    res = client.get("/log", headers=AUTH)
    assert res.status_code == 503
    assert res.json() == {"error": "log storage unavailable"}
