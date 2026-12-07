import datetime as dt
import time

from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.audit.entry import SOURCE_SERVER, AccessLogEntry, AccessLogSink
from app.middleware.request_id import _header


def client_ip(scope: Scope) -> str | None:
    """Atrás do gateway, o cliente da conexão é o Nginx: vale o X-Real-IP que ele define,
    depois o primeiro do X-Forwarded-For. Seguro porque só o gateway alcança o serviço."""
    real_ip = (_header(scope, "x-real-ip") or "").strip()
    if real_ip:
        return real_ip
    first = (_header(scope, "x-forwarded-for") or "").split(",")[0].strip()
    if first:
        return first
    client = scope.get("client")
    return client[0] if client else None


class AccessLogMiddleware:
    """Elo de auditoria. Fica por fora do JWT (dependência da rota) para os 401 também
    entrarem no log: no fim, lê o professional_id que current_professional gravou em
    request.state (o mesmo dicionário scope["state"])."""

    def __init__(self, app: ASGIApp, sink: AccessLogSink, service: str = "document") -> None:
        self.app = app
        self.sink = sink
        self.service = service

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        start = dt.datetime.now(dt.UTC)
        started = time.perf_counter()
        state = scope.setdefault("state", {})
        status = 500  # se a rota levantar exceção antes de responder
        started_response = False

        async def capture_status(message: Message) -> None:
            nonlocal status, started_response
            if message["type"] == "http.response.start":
                status = message["status"]
                started_response = True
            await send(message)

        try:
            await self.app(scope, receive, capture_status)
        except Exception:
            # Antes de responder, o cliente vai receber 500; depois, vale o status já enviado.
            if not started_response:
                status = 500
            raise
        finally:
            self.sink.write(
                AccessLogEntry(
                    timestamp=start,
                    service=self.service,
                    source=SOURCE_SERVER,
                    ip=client_ip(scope),
                    professional_id=state.get("professional_id"),
                    method=scope["method"],
                    route=scope["path"],
                    status=status,
                    duration_ms=int((time.perf_counter() - started) * 1000),
                    request_id=state.get("request_id"),
                )
            )
