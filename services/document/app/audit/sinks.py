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


_STOP = object()


class PostgresSink:
    """INSERT em audit.access_log numa thread própria, com fila limitada.

    A requisição só enfileira e nunca espera o banco. Com a fila cheia, descarta
    (best-effort); a cópia no stdout continua valendo. Uma conexão só, refeita
    depois de qualquer erro. Mesma ideia do PostgresSink do auth.
    """

    def __init__(self, connect: Callable[[], Connection], capacity: int = 1024) -> None:
        self._connect = connect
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
        """Para de aceitar entradas e espera a fila esvaziar."""
        with self._lock:
            if self._closed:
                return
            self._closed = True
        try:
            # Com o banco travado e a fila cheia, não espera para sempre: desiste e sai.
            self._queue.put(_STOP, timeout=timeout)
        except queue.Full:
            log.warning("fila do access log não esvaziou no shutdown")
            return
        self._thread.join(timeout)

    def _run(self) -> None:
        conn: Connection | None = None
        while (entry := self._queue.get()) is not _STOP:
            try:
                if conn is None:
                    conn = self._connect()
                conn.execute(INSERT_SQL, _params(entry))
            except Exception:
                log.warning("access log não gravado no banco", exc_info=True)
                if conn is not None:
                    try:
                        conn.close()
                    except Exception:
                        pass
                    conn = None
        if conn is not None:
            conn.close()


def _params(e: AccessLogEntry) -> tuple[Any, ...]:
    ts = e.timestamp.replace(microsecond=e.timestamp.microsecond // 1000 * 1000)  # milissegundos, como o contrato
    return (ts, e.service, e.source, e.ip, e.professional_id, e.method, e.route, e.status, e.duration_ms, e.request_id)
