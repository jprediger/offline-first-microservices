"""INSERT real em audit.access_log. Roda só com IT_DATABASE_URL definida."""

import datetime as dt
import os
import uuid

import psycopg
import pytest

from app.audit.sinks import PostgresSink, connector
from tests.test_sinks import sample

URL = os.environ.get("IT_DATABASE_URL")
pytestmark = pytest.mark.skipif(not URL, reason="IT_DATABASE_URL não definida")


def test_postgres_sink_writes_to_access_log():
    request_id = f"it-document-{uuid.uuid4()}"  # access_log é só inserção: id único, nada é apagado
    entry = sample(None)
    entry = entry.__class__(**{**entry.__dict__, "request_id": request_id})

    sink = PostgresSink(connector(URL), capacity=4)
    sink.write(entry)
    sink.close()

    with psycopg.connect(URL) as conn:
        row = conn.execute(
            'SELECT "timestamp", service, source, professional_id, route, status, duration_ms '
            "FROM audit.access_log WHERE request_id = %s",
            (request_id,),
        ).fetchone()
    assert row == (
        dt.datetime(2026, 11, 29, 17, 0, 0, 123000, tzinfo=dt.UTC),
        "document", "server", None, "/ficha/x/pdf", 200, 42,
    )
