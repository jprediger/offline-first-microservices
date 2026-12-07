import re

import pytest

from tests.conftest import ISSUED_BY_GO

UUID_V4 = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
ENCOUNTER = "c4a1f2e3-9b8d-4c7a-a6e5-3d2c1b0a3001"


def test_health_is_public_and_logged(client, sink):
    res = client.get("/health")
    assert res.status_code == 200
    [e] = sink.entries
    assert (e.service, e.source, e.route, e.status, e.professional_id) == ("document", "server", "/health", 200, None)
    assert UUID_V4.match(e.request_id) and res.headers["X-Request-ID"] == e.request_id


def test_without_token_returns_401_and_is_still_logged(client, sink):
    res = client.get(f"/ficha/{ENCOUNTER}/pdf")
    assert res.status_code == 401
    assert res.json() == {"error": "missing bearer token"}
    assert res.headers["WWW-Authenticate"].startswith("Bearer")
    [e] = sink.entries
    assert e.status == 401 and e.professional_id is None
    assert e.request_id == res.headers["X-Request-ID"]


@pytest.mark.parametrize("header", ["Basic abc", "Bearer", "Bearer abc.def.ghi"])
def test_bad_authorization_header_is_401(client, sink, header):
    res = client.get(f"/ficha/{ENCOUNTER}/pdf", headers={"Authorization": header})
    assert res.status_code == 401
    assert "error" in res.json()
    assert sink.entries[0].status == 401


def test_valid_token_passes_and_logs_professional(client, sink):
    res = client.post(
        f"/ficha/{ENCOUNTER}/email?debug=1",
        headers={
            "Authorization": f"bearer {ISSUED_BY_GO}",
            "X-Request-ID": "gw-req-1",
            "X-Real-IP": "10.0.0.15",
        },
    )
    # O JWT deixou passar; o atendimento não existe no clinical (fake vazio).
    assert res.status_code == 404
    assert res.json() == {"error": "encounter not found"}
    [e] = sink.entries
    assert e.professional_id == "CRM12345"
    assert e.request_id == "gw-req-1" and res.headers["X-Request-ID"] == "gw-req-1"
    assert e.ip == "10.0.0.15"
    assert (e.method, e.route, e.status) == ("POST", f"/ficha/{ENCOUNTER}/email", 404)
    assert e.duration_ms >= 0


@pytest.mark.parametrize(
    "incoming,reused",
    [
        ("6f1c2c1e-0000-4000-8000-000000000000", True),
        ("0123456789abcdef0123456789abcdef", True),
        ("abc def", False),
        ("a" * 129, False),
    ],
)
def test_request_id_reused_only_when_safe(client, sink, incoming, reused):
    client.get("/health", headers={"X-Request-ID": incoming})
    logged = sink.entries[0].request_id
    assert logged == incoming if reused else UUID_V4.match(logged)


def test_forwarded_for_used_when_no_real_ip(client, sink):
    client.get("/health", headers={"X-Forwarded-For": "203.0.113.9, 172.18.0.2"})
    assert sink.entries[0].ip == "203.0.113.9"


def test_unknown_route_is_logged(client, sink):
    res = client.get("/nao-existe")
    assert res.status_code == 404
    assert res.json() == {"error": "Not Found"}
    assert sink.entries[0].status == 404


def test_bad_path_param_after_auth_is_400(client, sink):
    res = client.get("/ficha/nao-e-uuid/pdf", headers={"Authorization": f"Bearer {ISSUED_BY_GO}"})
    assert res.status_code == 400
    assert res.json()["error"] == "invalid request"
    assert sink.entries[0].status == 400


def test_route_exception_is_logged_as_500(client, sink):
    @client.app.get("/boom")
    def boom():
        raise RuntimeError("boom")

    res = client.get("/boom")
    assert res.status_code == 500
    assert sink.entries[0].status == 500
    assert sink.entries[0].route == "/boom"
