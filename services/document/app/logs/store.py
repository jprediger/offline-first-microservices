"""Gravação dos logs offline do client em audit.access_log (source = 'client')."""

from collections.abc import Callable, Sequence
from typing import Any, Protocol

from app.audit.entry import AccessLogEntry
from app.audit.sinks import params

# Idempotente pelo request_id: o client reenvia o lote se a resposta se perder.
# A tabela é só inserção e não tem índice único, então a checagem é NOT EXISTS
# sob um advisory lock da transação, que serializa dois envios simultâneos.
LOCK_SQL = "SELECT pg_advisory_xact_lock(hashtext('audit.access_log:client'))"
# Quem espera o lock não pode cair no statement_timeout de 3 s da conexão.
TIMEOUT_SQL = "SET LOCAL statement_timeout = '30s'"
# O lote inteiro num INSERT só (arrays do unnest), para segurar o lock pouco tempo.
INSERT_SQL = """
INSERT INTO audit.access_log
    ("timestamp", service, source, ip, professional_id, method, route, status, duration_ms, request_id)
SELECT * FROM unnest(
    %s::timestamptz[], %s::text[], %s::text[], %s::text[], %s::text[],
    %s::text[], %s::text[], %s::smallint[], %s::integer[], %s::text[]
) AS t(ts, service, source, ip, professional_id, method, route, status, duration_ms, request_id)
WHERE NOT EXISTS (
    SELECT 1 FROM audit.access_log a WHERE a.source = 'client' AND a.request_id = t.request_id
)
RETURNING request_id
"""


# Leitura para a tela de auditoria do portal (GET /log). Os filtros nulos não restringem.
SEARCH_SQL = """
SELECT id, "timestamp", service, source, ip, professional_id, method, route, status, duration_ms,
       request_id, received_at
FROM audit.access_log
WHERE (%(service)s::text IS NULL OR service = %(service)s)
  AND (%(source)s::text IS NULL OR source = %(source)s)
  AND (%(professional_id)s::text IS NULL OR professional_id = %(professional_id)s)
ORDER BY "timestamp" DESC, id DESC
LIMIT %(limit)s OFFSET %(offset)s
"""


class ClientLogStore(Protocol):
    def save(self, entries: Sequence[AccessLogEntry]) -> set[str]:
        """Grava os que ainda não existem e devolve os request_id gravados agora."""
        ...

    def search(
        self, service: str | None, source: str | None, professional_id: str | None, limit: int, offset: int
    ) -> list[dict[str, Any]]:
        """Linhas de audit.access_log (todas as origens), da mais recente para a mais antiga."""
        ...


class PostgresClientLogStore:
    def __init__(self, connect: Callable[[], Any]) -> None:  # psycopg.Connection (usa transaction())
        self._connect = connect

    def save(self, entries: Sequence[AccessLogEntry]) -> set[str]:
        unique = list({e.request_id: e for e in reversed(entries)}.values())  # repetido no lote: vale o primeiro
        if not unique:
            return set()
        columns = [list(col) for col in zip(*(params(e) for e in unique))]
        conn = self._connect()
        try:
            with conn.transaction():
                conn.execute(TIMEOUT_SQL)
                conn.execute(LOCK_SQL)
                rows = conn.execute(INSERT_SQL, columns).fetchall()
                return {r[0] for r in rows}
        finally:
            conn.close()

    def search(
        self, service: str | None, source: str | None, professional_id: str | None, limit: int, offset: int
    ) -> list[dict[str, Any]]:
        from psycopg.rows import dict_row

        conn = self._connect()
        try:
            args = {
                "service": service, "source": source, "professional_id": professional_id,
                "limit": limit, "offset": offset,
            }
            return conn.cursor(row_factory=dict_row).execute(SEARCH_SQL, args).fetchall()
        finally:
            conn.close()
