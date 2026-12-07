import json
import logging
import queue
import sys
import threading
from collections.abc import Callable, Iterable
from typing import Any, Protocol, TextIO

from app.audit.entry import AccessLogEntry, AccessLogSink

log = logging.getLogger(__name__)

INSERT_SQL = """
INSERT INTO audit.access_log
    ("timestamp", service, source, ip, professional_id, method, route, status, duration_ms, request_id)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
"""


class StdoutSink:
    """Uma linha JSON por requisição, para docker compose logs -f."""

    def __init__(self, out: TextIO | None = None) -> None:
        self._out = out
        self._lock = threading.Lock()

    def write(self, entry: AccessLogEntry) -> None:
        # Compacto, igual ao Go e ao Java: um grep serve para os três serviços.
        line = json.dumps(entry.to_contract(), ensure_ascii=False, separators=(",", ":"))
        out = self._out or sys.stdout
        with self._lock:
            out.write(line + "\n")
            out.flush()


class MultiSink:
    """Grava em vários destinos; a falha de um não impede os outros."""

    def __init__(self, sinks: Iterable[AccessLogSink]) -> None:
        self._sinks = list(sinks)

    def write(self, entry: AccessLogEntry) -> None:
        for sink in self._sinks:
            try:
                sink.write(entry)
            except Exception:
                log.warning("access log não gravado", exc_info=True)


class Connection(Protocol):
    def execute(self, sql: str, params: Any) -> Any: ...
    def close(self) -> None: ...


def connector(url: str) -> Callable[[], Connection]:
    """Fábrica de conexões psycopg (autocommit) para o PostgresSink."""
    import psycopg

    # statement_timeout: um banco travado não prende a thread da fila para sempre.
    return lambda: psycopg.connect(url, autocommit=True, connect_timeout=3, options="-c statement_timeout=3000")


class PostgresSink:
    """INSERT síncrono em audit.access_log, numa conexão só, refeita depois de erro.

    Sozinho, faria a requisição esperar o banco: em produção roda dentro do
    AsyncSink (Decorator), como o JdbcAccessLogSink do clinical.
    """

    def __init__(self, connect: Callable[[], Connection]) -> None:
        self._connect = connect
        self._conn: Connection | None = None

    def write(self, entry: AccessLogEntry) -> None:
        try:
            if self._conn is None:
                self._conn = self._connect()
            self._conn.execute(INSERT_SQL, params(entry))
        except Exception:
            self.close()  # a próxima escrita reconecta
            raise

    def close(self) -> None:
        if self._conn is not None:
            try:
                self._conn.close()
            except Exception:
                pass
            self._conn = None


_STOP = object()


class AsyncSink:
    """Decorator: põe qualquer sink numa thread própria, com fila limitada.

    A requisição só enfileira e nunca espera o sink decorado. Com a fila cheia,
    descarta (best-effort); erro do decorado vai para o log do serviço. Mesma ideia
    do AsyncAccessLogSink do clinical.
    """

    def __init__(self, inner: AccessLogSink, capacity: int = 1024) -> None:
        self._inner = inner
        self._queue: queue.Queue[Any] = queue.Queue(maxsize=capacity)
        self._lock = threading.Lock()
        self._closed = False
        self.dropped = 0
        self._thread = threading.Thread(target=self._run, name="access-log-writer", daemon=True)
        self._thread.start()

    def write(self, entry: AccessLogEntry) -> None:
        with self._lock:
            if self._closed:
                return
            try:
                self._queue.put_nowait(entry)
            except queue.Full:
                self.dropped += 1
                log.warning("fila do access log cheia: entrada descartada")

    def close(self, timeout: float = 10) -> None:
        """Para de aceitar entradas, espera a fila esvaziar e fecha o decorado."""
        with self._lock:
            if self._closed:
                return
            self._closed = True
        try:
            # Com o destino travado e a fila cheia, não espera para sempre: desiste e sai.
            self._queue.put(_STOP, timeout=timeout)
        except queue.Full:
            log.warning("fila do access log não esvaziou no shutdown")
            return
        self._thread.join(timeout)

    def _run(self) -> None:
        while (entry := self._queue.get()) is not _STOP:
            try:
                self._inner.write(entry)
            except Exception:
                log.warning("access log não gravado no banco", exc_info=True)
        close = getattr(self._inner, "close", None)
        if close is not None:
            close()



def params(e: AccessLogEntry) -> tuple[Any, ...]:
    ts = e.timestamp.replace(microsecond=e.timestamp.microsecond // 1000 * 1000)  # milissegundos, como o contrato
    return (ts, e.service, e.source, e.ip, e.professional_id, e.method, e.route, e.status, e.duration_ms, e.request_id)
