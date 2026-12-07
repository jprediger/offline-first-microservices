"""Serviço document: ficha de atendimento (PDF), e-mail e logs gerados offline."""

import logging
import os
from contextlib import asynccontextmanager
from uuid import UUID

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.audit.entry import AccessLogSink
from app.audit.sinks import MultiSink, PostgresSink, StdoutSink, connector
from app.config import Settings
from app.middleware.access_log import AccessLogMiddleware
from app.middleware.request_id import RequestIdMiddleware
from app.security.jwt import CurrentProfessional

log = logging.getLogger(__name__)


def create_app(settings: Settings, sink: AccessLogSink | None = None) -> FastAPI:
    """Monta o app. Sem sink explícito: stdout + audit.access_log (se houver DATABASE_URL)."""
    db_sink = None
    if sink is None:
        sinks: list[AccessLogSink] = [StdoutSink()]
        if settings.database_url:
            db_sink = PostgresSink(connector(settings.database_url))
            sinks.append(db_sink)
        sink = MultiSink(sinks)

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        yield
        if db_sink is not None:
            db_sink.close()  # esvazia a fila antes de sair

    app = FastAPI(title="document", version="0.1.0", lifespan=lifespan)
    app.state.settings = settings

    # Chain of Responsibility. No Starlette o ÚLTIMO middleware adicionado é o MAIS
    # EXTERNO: a ordem efetiva é RequestId → AccessLog → (JWT por rota) → rota.
    app.add_middleware(AccessLogMiddleware, sink=sink)
    app.add_middleware(RequestIdMiddleware)

    _register_error_handlers(app)
    _register_routes(app)
    return app


def _register_error_handlers(app: FastAPI) -> None:
    """Erros no formato {"error": ...}, igual aos outros serviços."""

    @app.exception_handler(StarletteHTTPException)
    async def http_error(_: Request, exc: StarletteHTTPException) -> JSONResponse:
        return JSONResponse({"error": exc.detail}, status_code=exc.status_code, headers=exc.headers)

    @app.exception_handler(Exception)
    async def unexpected_error(_: Request, exc: Exception) -> JSONResponse:
        log.error("erro não tratado", exc_info=exc)
        return JSONResponse({"error": "internal error"}, status_code=500)

    @app.exception_handler(RequestValidationError)
    async def validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
        details = [f"{'.'.join(str(p) for p in e['loc'])}: {e['msg']}" for e in exc.errors()]
        return JSONResponse({"error": "invalid request", "details": details}, status_code=400)


def _register_routes(app: FastAPI) -> None:
    @app.get("/health")
    def health() -> dict[str, str]:
        return {"status": "ok", "service": "document"}

    # Esqueletos das rotas do E7: já passam pela cadeia (JWT + auditoria).
    @app.get("/ficha/{encounter_id}/pdf")
    def encounter_pdf(encounter_id: UUID, professional: CurrentProfessional):
        raise HTTPException(501, detail="not implemented yet")

    @app.post("/ficha/{encounter_id}/email")
    def encounter_email(encounter_id: UUID, professional: CurrentProfessional):
        raise HTTPException(501, detail="not implemented yet")

    @app.post("/log")
    def client_logs(professional: CurrentProfessional):
        raise HTTPException(501, detail="not implemented yet")


def app_from_env() -> FastAPI:
    """Fábrica usada pelo uvicorn (--factory). Sem JWT_SECRET forte o serviço não sobe."""
    return create_app(Settings.from_env(os.environ))
