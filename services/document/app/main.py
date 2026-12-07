"""Serviço document: ficha de atendimento (PDF), e-mail e logs gerados offline."""

import logging
import os
from contextlib import asynccontextmanager
from typing import Annotated
from uuid import UUID

from fastapi import FastAPI, HTTPException, Path, Request
from fastapi.exceptions import RequestValidationError
from fastapi.openapi.utils import get_openapi
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field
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

    app = FastAPI(
        title="document",
        version="0.1.0",
        description=(
            "Ficha de atendimento em PDF, envio por e-mail e recebimento dos logs gerados "
            "offline no client. Todas as rotas, menos `/health`, exigem o JWT emitido por "
            "`POST /auth/login` (serviço auth) no header `Authorization: Bearer <token>`."
        ),
        openapi_tags=OPENAPI_TAGS,
        # Relativo: o "Testar" do Scalar chama o próprio gateway, seja qual for a porta.
        servers=[{"url": "/", "description": "API Gateway"}],
        # A UI de documentação é o Scalar do gateway (/docs); aqui só o /openapi.json.
        docs_url=None,
        redoc_url=None,
        lifespan=lifespan,
    )
    app.openapi = lambda: _openapi(app)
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


OPENAPI_TAGS = [
    {"name": "ficha", "description": "Ficha de atendimento: PDF e envio por e-mail."},
    {"name": "log", "description": "Logs de acesso registrados offline no client."},
    {"name": "health"},
]


class ErrorResponse(BaseModel):
    """Formato de erro comum aos três serviços."""

    error: str = Field(description="Mensagem genérica do erro")
    details: list[str] | None = Field(
        default=None, description='Só na validação (400): um item por campo, ex.: "encounter_id: ..."'
    )


def _error(description: str) -> dict:
    return {"model": ErrorResponse, "description": description}


# Respostas de erro das rotas protegidas (o 400 entra no lugar do 422 em _openapi).
PROTECTED_ERRORS = {
    401: _error("Token ausente, inválido ou expirado"),
    501: _error("Ainda não implementada (E7)"),
}


def _openapi(app: FastAPI) -> dict:
    """OpenAPI do FastAPI com os erros como o serviço responde de fato.

    O FastAPI documenta toda validação como 422 (HTTPValidationError), mas o handler
    de RequestValidationError responde 400 no formato {"error", "details"}.
    """
    if app.openapi_schema:
        return app.openapi_schema
    schema = get_openapi(
        title=app.title,
        version=app.version,
        description=app.description,
        routes=app.routes,
        tags=app.openapi_tags,
        servers=app.servers,
    )
    for path_item in schema.get("paths", {}).values():
        for op in path_item.values():
            responses = op.get("responses", {})
            if responses.pop("422", None) is not None:
                responses["400"] = {
                    "description": "Corpo, JSON ou parâmetro inválido",
                    "content": {"application/json": {"schema": {"$ref": "#/components/schemas/ErrorResponse"}}},
                }
    for unused in ("HTTPValidationError", "ValidationError"):
        schema.get("components", {}).get("schemas", {}).pop(unused, None)
    app.openapi_schema = schema
    return schema


def _register_routes(app: FastAPI) -> None:
    @app.get(
        "/health",
        tags=["health"],
        summary="Health check",
        description="Pública. Pelo gateway: `GET /health/document`.",
    )
    def health() -> dict[str, str]:
        return {"status": "ok", "service": "document"}

    # Esqueletos das rotas do E7: já passam pela cadeia (JWT + auditoria).
    @app.get(
        "/ficha/{encounter_id}/pdf",
        tags=["ficha"],
        summary="Gera e baixa a ficha do atendimento em PDF",
        responses={200: {"content": {"application/pdf": {}}, "description": "A ficha em PDF"}, **PROTECTED_ERRORS},
    )
    def encounter_pdf(
        encounter_id: Annotated[UUID, Path(description="Id do atendimento")], professional: CurrentProfessional
    ):
        raise HTTPException(501, detail="not implemented yet")

    @app.post(
        "/ficha/{encounter_id}/email",
        tags=["ficha"],
        summary="Envia a ficha por e-mail",
        description="Envia a ficha do atendimento em anexo para o paciente ou um familiar.",
        responses=PROTECTED_ERRORS,
    )
    def encounter_email(
        encounter_id: Annotated[UUID, Path(description="Id do atendimento")], professional: CurrentProfessional
    ):
        raise HTTPException(501, detail="not implemented yet")

    @app.post(
        "/log",
        tags=["log"],
        summary="Recebe os logs de acesso gerados offline",
        description="Enviados pelo client no sync; entram em audit.access_log com source = \"client\".",
        responses=PROTECTED_ERRORS,
    )
    def client_logs(professional: CurrentProfessional):
        raise HTTPException(501, detail="not implemented yet")


def app_from_env() -> FastAPI:
    """Fábrica usada pelo uvicorn (--factory). Sem JWT_SECRET forte o serviço não sobe."""
    return create_app(Settings.from_env(os.environ))
