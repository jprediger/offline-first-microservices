"""Serviço document: ficha de atendimento (PDF), e-mail e logs gerados offline."""

import logging
import os
from contextlib import asynccontextmanager
from typing import Annotated, Literal
from uuid import UUID
from zoneinfo import ZoneInfo

from email_validator import EmailNotValidError, validate_email
from fastapi import Body, FastAPI, HTTPException, Path, Query, Request, Response
from fastapi.exceptions import RequestValidationError
from fastapi.openapi.utils import get_openapi
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.audit.entry import SOURCE_CLIENT, AccessLogEntry, AccessLogSink
from app.audit.sinks import AsyncSink, MultiSink, PostgresSink, StdoutSink, connector
from app.clinical_client.adapter import HttpClinicalAdapter
from app.clinical_client.port import (
    ClinicalUnavailable,
    EncounterDetails,
    EncounterNotFound,
    EncounterProvider,
    RequestContext,
)
from app.config import Settings
from app.logs.store import ClientLogStore, PostgresClientLogStore
from app.mail.sender import Attachment, MailSender, MailUnavailable, SmtpMailSender
from app.middleware.access_log import AccessLogMiddleware, client_ip
from app.middleware.request_id import RequestIdMiddleware
from app.report.pdf import render_encounter
from app.schemas import (
    AccessLogPage,
    AccessLogRecord,
    ClientLogBatch,
    ClientLogResult,
    EmailRequest,
    EmailSent,
    ErrorResponse,
)
from app.security.jwt import CurrentProfessional, bearer_token

log = logging.getLogger(__name__)


def create_app(
    settings: Settings,
    sink: AccessLogSink | None = None,
    encounters: EncounterProvider | None = None,
    mailer: MailSender | None = None,
    log_store: ClientLogStore | None = None,
) -> FastAPI:
    """Monta o app. O que não vier pronto (os testes passam fakes) sai das Settings:
    stdout + audit.access_log, adapter HTTP do clinical, SMTP e o store dos logs do
    client (este só com DATABASE_URL)."""
    db_sink = None
    client_echo: AccessLogSink | None = None
    if sink is None:
        stdout = StdoutSink()
        sinks: list[AccessLogSink] = [stdout]
        if settings.database_url:
            db_sink = AsyncSink(PostgresSink(connector(settings.database_url)))  # Decorator
            sinks.append(db_sink)
        sink = MultiSink(sinks)
        client_echo = stdout  # os logs do client também aparecem no docker compose logs
    adapter = None
    if encounters is None:
        encounters = adapter = HttpClinicalAdapter(settings.clinical_url)
    if mailer is None:
        mailer = SmtpMailSender(settings.smtp_host, settings.smtp_port, settings.smtp_from)
    if log_store is None and settings.database_url:
        log_store = PostgresClientLogStore(connector(settings.database_url))

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        yield
        if db_sink is not None:
            db_sink.close()  # esvazia a fila antes de sair
        if adapter is not None:
            adapter.close()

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
    app.state.encounters = encounters
    app.state.mailer = mailer
    app.state.log_store = log_store
    app.state.client_echo = client_echo
    app.state.timezone = ZoneInfo(settings.timezone)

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
    {"name": "log", "description": "Logs de acesso: recebimento dos logs offline do client e consulta da auditoria."},
    {"name": "health"},
]


def _error(description: str) -> dict:
    return {"model": ErrorResponse, "description": description}


# Respostas de erro das rotas protegidas (o 400 entra no lugar do 422 em _openapi).
PROTECTED_ERRORS = {401: _error("Token ausente, inválido ou expirado")}
NOT_FOUND = {404: _error("Atendimento não encontrado no clinical")}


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

    @app.get(
        "/ficha/{encounter_id}/pdf",
        tags=["ficha"],
        summary="Gera e baixa a ficha do atendimento em PDF",
        description=(
            "Busca o atendimento, as avaliações, as medicações e o prontuário no clinical "
            "(chamada interna `GET /interno/ficha/{id}`, com o mesmo token e o mesmo "
            "`X-Request-ID`) e devolve a ficha em PDF, com os horários no fuso de Brasília."
        ),
        response_class=Response,
        responses={
            200: {"content": {"application/pdf": {}}, "description": "A ficha em PDF (download)"},
            **PROTECTED_ERRORS,
            **NOT_FOUND,
            503: _error("Clinical indisponível"),
        },
    )
    def encounter_pdf(
        encounter_id: Annotated[UUID, Path(description="Id do atendimento")],
        professional: CurrentProfessional,
        request: Request,
    ) -> Response:
        details = _load(request, encounter_id)
        pdf = render_encounter(details, request.app.state.timezone)
        return Response(
            pdf,
            media_type="application/pdf",
            headers={"Content-Disposition": f'attachment; filename="{_filename(encounter_id)}"'},
        )

    @app.post(
        "/ficha/{encounter_id}/email",
        tags=["ficha"],
        summary="Envia a ficha por e-mail",
        description=(
            "Gera a ficha em PDF e envia em anexo. Sem `to` (ou sem corpo), vai para o e-mail "
            "cadastrado do paciente; com `to`, para outro endereço, como o de um familiar. "
            "Paciente sem e-mail e sem `to` é 400."
        ),
        responses={
            **PROTECTED_ERRORS,
            **NOT_FOUND,
            503: _error("Clinical ou servidor de e-mail indisponível"),
        },
    )
    def encounter_email(
        encounter_id: Annotated[UUID, Path(description="Id do atendimento")],
        professional: CurrentProfessional,
        request: Request,
        body: Annotated[EmailRequest | None, Body()] = None,
    ) -> EmailSent:
        details = _load(request, encounter_id)
        to = body.to if body and body.to else None
        if to is None:
            if not details.patient.email:
                raise HTTPException(400, detail="patient has no email; inform 'to'")
            try:
                # O e-mail do cadastro não passou pelo EmailStr: sem isso, o SMTP recusaria e viraria 503.
                to = validate_email(details.patient.email, check_deliverability=False).normalized
            except EmailNotValidError:
                raise HTTPException(400, detail="patient email is invalid; inform 'to'") from None
        pdf = render_encounter(details, request.app.state.timezone)
        try:
            request.app.state.mailer.send(
                to,
                "Ficha de atendimento",
                _email_body(details),
                Attachment(_filename(encounter_id), pdf, "application/pdf"),
            )
        except MailUnavailable:
            log.warning("e-mail da ficha não enviado", exc_info=True)
            raise HTTPException(503, detail="mail service unavailable") from None
        return EmailSent(status="sent", to=to)

    @app.post(
        "/log",
        tags=["log"],
        summary="Recebe os logs de acesso gerados offline",
        description=(
            "Enviados pelo client no sync, em lotes de até 1000. Entram em `audit.access_log` "
            'com `source = "client"`, o `professional_id` do token e o IP de quem enviou. '
            "Idempotente pelo `request_id`: reenviar o lote não duplica registros."
        ),
        responses={**PROTECTED_ERRORS, 503: _error("Banco de auditoria indisponível")},
    )
    def client_logs(batch: ClientLogBatch, professional: CurrentProfessional, request: Request) -> ClientLogResult:
        store: ClientLogStore | None = request.app.state.log_store
        if store is None:
            raise HTTPException(503, detail="log storage unavailable")
        ip = client_ip(request.scope)
        entries = [
            AccessLogEntry(
                timestamp=e.timestamp,
                service=e.service,
                source=SOURCE_CLIENT,
                ip=ip,
                professional_id=professional.registration,
                method=e.method,
                route=e.route.split("?", 1)[0].split("#", 1)[0],  # query nunca vai para o log (LGPD)
                status=e.status,
                duration_ms=e.duration_ms,
                request_id=e.request_id,
            )
            for e in batch.entries
        ]
        try:
            inserted = store.save(entries)  # request_id dos que entraram agora
        except Exception:
            log.error("logs do client não gravados", exc_info=True)
            raise HTTPException(503, detail="log storage unavailable") from None
        echo: AccessLogSink | None = request.app.state.client_echo
        if echo is not None:
            pending = set(inserted)
            for entry in entries:
                if entry.request_id in pending:  # só o que entrou agora; repetido no lote sai uma vez
                    pending.discard(entry.request_id)
                    echo.write(entry)
        return ClientLogResult(
            received=len(entries), inserted=len(inserted), duplicates=len(entries) - len(inserted)
        )

    @app.get(
        "/log",
        tags=["log"],
        summary="Lista os logs de acesso (auditoria)",
        description=(
            "Consulta `audit.access_log` para a tela de auditoria do portal: requisições dos três "
            "serviços (`source = \"server\"`) e logs enviados pelo client (`source = \"client\"`), "
            "do mais recente ao mais antigo. Filtros opcionais por serviço, origem e profissional; "
            "paginação por `limit` (até 500) e `offset`."
        ),
        responses={**PROTECTED_ERRORS, 503: _error("Banco de auditoria indisponível")},
    )
    def access_logs(
        professional: CurrentProfessional,
        request: Request,
        service: Annotated[Literal["auth", "clinical", "document"] | None, Query(description="Serviço")] = None,
        source: Annotated[Literal["server", "client"] | None, Query(description="Origem do registro")] = None,
        professional_id: Annotated[str | None, Query(max_length=32, description="Registro do profissional")] = None,
        limit: Annotated[int, Query(ge=1, le=500, description="Itens por página")] = 50,
        offset: Annotated[int, Query(ge=0, description="Itens a pular")] = 0,
    ) -> AccessLogPage:
        store: ClientLogStore | None = request.app.state.log_store
        if store is None:
            raise HTTPException(503, detail="log storage unavailable")
        try:
            rows = store.search(service, source, professional_id, limit, offset)
        except Exception:
            log.error("auditoria não consultada", exc_info=True)
            raise HTTPException(503, detail="log storage unavailable") from None
        return AccessLogPage(items=[AccessLogRecord(**r) for r in rows], limit=limit, offset=offset)


def _load(request: Request, encounter_id: UUID) -> EncounterDetails:
    """Busca no clinical repassando o token do profissional e o request_id."""
    ctx = RequestContext(
        token=bearer_token(request.headers.get("authorization")) or "",
        request_id=getattr(request.state, "request_id", None),
    )
    try:
        return request.app.state.encounters.get_details(encounter_id, ctx)
    except EncounterNotFound:
        raise HTTPException(404, detail="encounter not found") from None
    except ClinicalUnavailable:
        log.warning("clinical indisponível", exc_info=True)
        raise HTTPException(503, detail="clinical service unavailable") from None


def _filename(encounter_id: UUID) -> str:
    return f"ficha-{encounter_id}.pdf"


def _email_body(d: EncounterDetails) -> str:
    name = d.patient.name or "paciente"
    return (
        f"Segue em anexo a ficha do atendimento de {name}.\n\n"
        "Mensagem automática do medicalfield; não responda este e-mail.\n"
    )


def app_from_env() -> FastAPI:
    """Fábrica usada pelo uvicorn (--factory). Sem JWT_SECRET forte o serviço não sobe."""
    return create_app(Settings.from_env(os.environ))
