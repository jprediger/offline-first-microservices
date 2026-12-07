import datetime as dt
import io
import json
import threading
import time

from app.audit.entry import AccessLogEntry
from app.audit.sinks import MultiSink, PostgresSink, StdoutSink


def sample(professional_id: str | None = "CRM12345") -> AccessLogEntry:
    return AccessLogEntry(
        timestamp=dt.datetime(2026, 11, 29, 17, 0, 0, 123456, tzinfo=dt.UTC),
        service="document",
        source="server",
        ip="10.0.0.15",
        professional_id=professional_id,
        method="GET",
        route="/ficha/x/pdf",
        status=200,
        duration_ms=42,
        request_id="req-1",
    )


def test_stdout_line_follows_contract():
    out = io.StringIO()
    StdoutSink(out).write(sample(None))
    line = out.getvalue()
    assert line.endswith("\n") and line.count("\n") == 1
    data = json.loads(line)
    assert list(data) == [
        "timestamp", "service", "source", "ip", "professional_id",
        "method", "route", "status", "duration_ms", "request_id",
    ]
    assert data["timestamp"] == "2026-11-29T17:00:00.123Z"
    assert data["professional_id"] is None
    assert data["status"] == 200 and data["duration_ms"] == 42


def test_multi_survives_failing_sink():
    got = []

    class Failing:
        def write(self, entry):
            raise RuntimeError("boom")

    class Recording:
        def write(self, entry):
            got.append(entry)

    MultiSink([Failing(), Recording()]).write(sample())
    assert len(got) == 1


class FakeConn:
    def __init__(self, calls, fail=False, gate=None):
        self.calls, self.fail, self.gate, self.closed = calls, fail, gate, False

    def execute(self, sql, params):
        if self.gate is not None:
            self.gate.wait(5)
        if self.fail:
            raise RuntimeError("db down")
        self.calls.append(params)

    def close(self):
        self.closed = True


def test_postgres_sink_inserts_contract_fields_and_drains_on_close():
    calls = []
    sink = PostgresSink(lambda: FakeConn(calls), capacity=8)
    sink.write(sample())
    sink.write(sample(None))
    sink.close()
    assert len(calls) == 2
    ts, service, source, ip, prof, method, route, status, duration, req = calls[0]
    assert ts == dt.datetime(2026, 11, 29, 17, 0, 0, 123000, tzinfo=dt.UTC)  # milissegundos
    assert (service, source, ip, prof, method, route, status, duration, req) == (
        "document", "server", "10.0.0.15", "CRM12345", "GET", "/ficha/x/pdf", 200, 42, "req-1",
    )
    assert calls[1][4] is None


def test_postgres_sink_never_blocks_and_drops_when_full():
    calls, gate = [], threading.Event()
    sink = PostgresSink(lambda: FakeConn(calls, gate=gate), capacity=1)
    start = time.monotonic()
    for _ in range(10):
        sink.write(sample())
    assert time.monotonic() - start < 1
    gate.set()
    sink.close()
    assert sink.dropped > 0
    assert len(calls) + sink.dropped == 10


def test_postgres_sink_reconnects_after_error():
    calls, conns = [], []

    def connect():
        conn = FakeConn(calls, fail=not conns)  # só a primeira conexão falha
        conns.append(conn)
        return conn

    sink = PostgresSink(connect, capacity=8)
    sink.write(sample())
    sink.write(sample())
    sink.close()
    assert len(conns) == 2 and conns[0].closed
    assert len(calls) == 1


def test_postgres_sink_write_after_close_is_ignored():
    calls = []
    sink = PostgresSink(lambda: FakeConn(calls), capacity=2)
    sink.close()
    sink.write(sample())
    sink.close()
    assert calls == []


def test_stdout_line_is_compact_like_other_services():
    out = io.StringIO()
    StdoutSink(out).write(sample("CRM12345"))
    assert '"service":"document","source":"server"' in out.getvalue()
