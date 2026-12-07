"""PostgresClientLogStore contra o banco real. Roda só com IT_DATABASE_URL definida."""

import datetime as dt
import os
import uuid

import psycopg
import pytest

from app.audit.entry import SOURCE_CLIENT, AccessLogEntry
from app.audit.sinks import connector
from app.logs.store import PostgresClientLogStore

URL = os.environ.get("IT_DATABASE_URL")
pytestmark = pytest.mark.skipif(not URL, reason="IT_DATABASE_URL não definida")


def client_entry(request_id: str, **overrides) -> AccessLogEntry:
    fields = dict(
        timestamp=dt.datetime(2026, 12, 7, 13, 0, 0, 250000, tzinfo=dt.UTC),
        service="clinical",
        source=SOURCE_CLIENT,
        ip="10.0.0.15",
        professional_id="CRM12345",
        method="POST",
        route="/atendimento",
        status=None,
        duration_ms=None,
        request_id=request_id,
    )
    fields.update(overrides)
    return AccessLogEntry(**fields)


def rows(request_id: str):
    with psycopg.connect(URL) as conn:
        return conn.execute(
            'SELECT "timestamp", service, source, ip, professional_id, method, route, status, duration_ms '
            "FROM audit.access_log WHERE request_id = %s",
            (request_id,),
        ).fetchall()


def test_inserts_client_logs_once():
    a, b = f"it-client-{uuid.uuid4()}", f"it-client-{uuid.uuid4()}"
    store = PostgresClientLogStore(connector(URL))

    assert store.save([client_entry(a), client_entry(b, status=201, duration_ms=30)]) == {a, b}
    assert store.save([client_entry(a), client_entry(a)]) == set()  # reenvio e repetido no lote

    assert rows(a) == [
        (dt.datetime(2026, 12, 7, 13, 0, 0, 250000, tzinfo=dt.UTC), "clinical", "client", "10.0.0.15",
         "CRM12345", "POST", "/atendimento", None, None)
    ]
    assert rows(b)[0][7:] == (201, 30)


def test_server_row_with_same_request_id_does_not_block_client_row():
    rid = f"it-client-{uuid.uuid4()}"
    with psycopg.connect(URL, autocommit=True) as conn:
        conn.execute(
            'INSERT INTO audit.access_log ("timestamp", service, source, method, route, status, duration_ms, request_id) '
            "VALUES (now(), 'clinical', 'server', 'POST', '/sync/push', 200, 5, %s)",
            (rid,),
        )
    assert PostgresClientLogStore(connector(URL)).save([client_entry(rid)]) == {rid}
    assert sorted(r[2] for r in rows(rid)) == ["client", "server"]


def test_search_filters_and_orders_newest_first():
    prof = f"IT{uuid.uuid4().hex[:8]}"  # profissional único: isola o teste dos outros registros
    store = PostgresClientLogStore(connector(URL))
    old = client_entry(f"it-client-{uuid.uuid4()}", professional_id=prof)
    new = client_entry(f"it-client-{uuid.uuid4()}", professional_id=prof, service="document",
                       timestamp=dt.datetime(2026, 12, 7, 14, 0, tzinfo=dt.UTC))
    store.save([old, new])

    found = store.search(None, "client", prof, 50, 0)
    assert [r["request_id"] for r in found] == [new.request_id, old.request_id]
    assert found[0]["service"] == "document" and found[0]["received_at"] is not None
    assert [r["request_id"] for r in store.search("clinical", None, prof, 50, 0)] == [old.request_id]
    assert [r["request_id"] for r in store.search(None, None, prof, 1, 1)] == [old.request_id]
