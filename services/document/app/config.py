"""Configuração do document, lida das variáveis de ambiente."""

from collections.abc import Mapping
from dataclasses import dataclass

# 256 bits, o mínimo para HS256 (mesma regra do auth e do clinical).
MIN_SECRET_BYTES = 32


class SettingsError(ValueError):
    """Configuração ausente ou insegura: o serviço não deve subir assim."""


@dataclass(frozen=True)
class Settings:
    jwt_secret: str
    database_url: str | None  # None: log de acesso só no stdout (usado nos testes)

    @classmethod
    def from_env(cls, env: Mapping[str, str]) -> "Settings":
        secret = env.get("JWT_SECRET", "")
        if len(secret.encode()) < MIN_SECRET_BYTES:
            raise SettingsError(f"JWT_SECRET must have at least {MIN_SECRET_BYTES} bytes")
        return cls(jwt_secret=secret, database_url=env.get("DATABASE_URL") or None)
