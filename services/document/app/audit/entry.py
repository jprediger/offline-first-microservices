import datetime as dt
from dataclasses import dataclass
from typing import Any, Protocol

SOURCE_SERVER = "server"
SOURCE_CLIENT = "client"  # logs do client offline, via POST /log (E7)


@dataclass(frozen=True)
class AccessLogEntry:
    """Uma linha do log de acesso. Nunca leva corpo de requisição nem dado de paciente (LGPD)."""

    timestamp: dt.datetime  # início da requisição, com fuso
    service: str
    source: str
    ip: str | None
    professional_id: str | None  # None: requisição não autenticada
    method: str
    route: str  # caminho sem a query string
    status: int | None  # None: log do client sem resposta (offline)
    duration_ms: int | None
    request_id: str | None

    def to_contract(self) -> dict[str, Any]:
        """Os campos do contrato, nessa ordem, com o timestamp em UTC e milissegundos."""
        ts = self.timestamp.astimezone(dt.UTC)
        return {
            "timestamp": ts.strftime("%Y-%m-%dT%H:%M:%S.") + f"{ts.microsecond // 1000:03d}Z",
            "service": self.service,
            "source": self.source,
            "ip": self.ip,
            "professional_id": self.professional_id,
            "method": self.method,
            "route": self.route,
            "status": self.status,
            "duration_ms": self.duration_ms,
            "request_id": self.request_id,
        }


class AccessLogSink(Protocol):
    """Destino do log. Best-effort: nunca deve falhar a requisição."""

    def write(self, entry: AccessLogEntry) -> None: ...
