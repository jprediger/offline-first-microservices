"""Corpos de requisição e resposta das rotas do document (OpenAPI gerado daqui)."""

import datetime as dt
from typing import Literal

from pydantic import AwareDatetime, BaseModel, ConfigDict, EmailStr, Field

SAFE_REQUEST_ID = r"^[A-Za-z0-9._:-]{1,128}$"  # mesma regra do RequestIdMiddleware


class ErrorResponse(BaseModel):
    """Formato de erro comum aos três serviços."""

    error: str = Field(description="Mensagem genérica do erro")
    details: list[str] | None = Field(
        default=None, description='Só na validação (400): um item por campo, ex.: "encounter_id: ..."'
    )


class EmailRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    to: EmailStr | None = Field(
        default=None,
        description="Destinatário (ex.: um familiar). Sem ele, vai para o e-mail do paciente.",
        examples=["familia@example.com"],
    )


class EmailSent(BaseModel):
    status: Literal["sent"]
    to: str = Field(description="Para quem a ficha foi enviada")


class ClientLogEntry(BaseModel):
    """Uma requisição feita pelo client, registrada no dispositivo enquanto estava offline.

    `source`, `professional_id` e `ip` não vêm do client: o servidor preenche com
    `client`, o `sub` do token e o IP de quem enviou o lote.
    """

    model_config = ConfigDict(extra="forbid")

    timestamp: AwareDatetime = Field(description="Horário do dispositivo, ISO 8601 com fuso")
    service: Literal["auth", "clinical", "document"]
    method: str = Field(pattern=r"^[A-Z]{1,10}$", examples=["POST"])
    route: str = Field(
        pattern=r"^/", max_length=2048, description="Caminho; a query string é descartada", examples=["/atendimento"]
    )
    status: int | None = Field(default=None, ge=100, le=599, description="null se a requisição não teve resposta")
    duration_ms: int | None = Field(default=None, ge=0, le=2_147_483_647)
    request_id: str = Field(
        pattern=SAFE_REQUEST_ID, description="Id gerado no client; reenviar o mesmo id não duplica o registro"
    )


class ClientLogBatch(BaseModel):
    model_config = ConfigDict(extra="forbid")

    entries: list[ClientLogEntry] = Field(min_length=1, max_length=1000)


class ClientLogResult(BaseModel):
    received: int = Field(description="Itens no lote")
    inserted: int = Field(description="Gravados agora em audit.access_log")
    duplicates: int = Field(description="Já recebidos antes (mesmo request_id), ignorados")




class AccessLogRecord(BaseModel):
    """Uma linha de audit.access_log, como a tela de auditoria do portal mostra."""

    id: int
    timestamp: dt.datetime = Field(description="Início da requisição (no client, horário do dispositivo)")
    service: str
    source: Literal["server", "client"]
    ip: str | None
    professional_id: str | None
    method: str
    route: str
    status: int | None
    duration_ms: int | None
    request_id: str | None
    received_at: dt.datetime = Field(description="Quando o registro chegou ao banco")


class AccessLogPage(BaseModel):
    items: list[AccessLogRecord] = Field(description="Do mais recente ao mais antigo")
    limit: int
    offset: int
