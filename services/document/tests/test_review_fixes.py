"""Casos levantados no code review do E3/E4."""

import asyncio
import threading
import time

import pytest

from app.audit.sinks import AsyncSink, PostgresSink
from app.middleware.access_log import AccessLogMiddleware
from tests.conftest import MemorySink
from tests.test_sinks import FakeConn, sample


def test_close_does_not_hang_when_database_is_stuck():
    gate = threading.Event()  # nunca liberado: o banco "travou"
    sink = AsyncSink(PostgresSink(lambda: FakeConn([], gate=gate)), capacity=1)
    sink.write(sample())
    time.sleep(0.2)  # o worker pega a primeira e trava no banco
    sink.write(sample())  # esta enche a fila
    start = time.monotonic()
    sink.close(timeout=0.3)
    assert time.monotonic() - start < 2
    gate.set()


def test_unhandled_error_is_json(client, sink):
    @client.app.get("/boom")
    def boom():
        raise RuntimeError("detalhe interno")

    res = client.get("/boom")
    assert res.status_code == 500
    assert res.json() == {"error": "internal error"}
    assert sink.entries[0].status == 500


def test_failure_after_response_started_keeps_sent_status():
    async def app(scope, receive, send):
        await send({"type": "http.response.start", "status": 200, "headers": []})
        raise RuntimeError("falhou no meio do corpo")

    memory = MemorySink()
    middleware = AccessLogMiddleware(app, sink=memory)
    scope = {"type": "http", "method": "GET", "path": "/ficha/x/pdf", "headers": [], "client": ("1.2.3.4", 1)}

    async def send(_):
        pass

    with pytest.raises(RuntimeError):
        asyncio.run(middleware(scope, None, send))
    assert memory.entries[0].status == 200
