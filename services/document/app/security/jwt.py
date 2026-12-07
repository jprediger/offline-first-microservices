"""Validação do JWT do auth com a chave compartilhada, sem chamar o auth.

Espelha as regras do Go (services/auth/internal/token): só HS256, issuer
"medicalfield-auth", "exp" obrigatório e "sub" não vazio.
"""

from dataclasses import dataclass
from typing import Annotated

import jwt
from fastapi import Depends, HTTPException, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

ISSUER = "medicalfield-auth"

# Só para o OpenAPI: declara o esquema bearerAuth nas rotas que usam CurrentProfessional
# (o cadeado no Scalar). A leitura e as mensagens de erro continuam em current_professional.
_bearer_scheme = HTTPBearer(
    scheme_name="bearerAuth",
    bearerFormat="JWT",
    description="Token de `POST /auth/login`, sem o prefixo Bearer",
    auto_error=False,
)


class InvalidToken(Exception):
    """Token malformado, com assinatura errada, de outro emissor ou vencido."""


@dataclass(frozen=True)
class Professional:
    registration: str  # claim "sub": CRM12345, COREN54321, RES0001
    role: str | None
    name: str | None
    registration_type: str | None


def decode_token(raw: str, secret: str) -> Professional:
    try:
        claims = jwt.decode(
            raw,
            secret,
            algorithms=["HS256"],  # lista fixa: barra "none", HS512, RS256...
            issuer=ISSUER,
            options={"require": ["exp", "iss", "sub"]},
        )
    except jwt.PyJWTError as e:
        raise InvalidToken(str(e)) from e
    sub = claims.get("sub")
    if not isinstance(sub, str) or not sub.strip():
        raise InvalidToken("missing subject")
    return Professional(
        registration=sub,
        role=claims.get("role"),
        name=claims.get("name"),
        registration_type=claims.get("registration_type"),
    )


def _unauthorized(message: str) -> HTTPException:
    return HTTPException(401, detail=message, headers={"WWW-Authenticate": 'Bearer realm="medicalfield"'})


def bearer_token(header: str | None) -> str | None:
    """Extrai o token; o esquema "Bearer" é case-insensitive (RFC 6750)."""
    if not header:
        return None
    scheme, _, token = header.partition(" ")
    token = token.strip()
    if scheme.lower() != "bearer" or not token:
        return None
    return token


def current_professional(
    request: Request,
    _: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer_scheme)],
) -> Professional:
    """Elo JWT como dependência por rota: /health fica de fora sem lista de exceções.

    Barra com 401 ou grava o registro em request.state.professional_id, que o
    AccessLogMiddleware lê na volta da requisição.
    """
    raw = bearer_token(request.headers.get("authorization"))
    if raw is None:
        raise _unauthorized("missing bearer token")
    try:
        professional = decode_token(raw, request.app.state.settings.jwt_secret)
    except InvalidToken:
        raise _unauthorized("invalid or expired token") from None
    request.state.professional_id = professional.registration
    return professional


CurrentProfessional = Annotated[Professional, Depends(current_professional)]
