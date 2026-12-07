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
    clinical_url: str = "http://clinical:8080"  # rede interna do compose, sem o gateway
    smtp_host: str = "mailpit"
    smtp_port: int = 1025
    smtp_from: str = "medicalfield@localhost"
    timezone: str = "America/Sao_Paulo"  # fuso dos horários impressos na ficha

    @classmethod
    def from_env(cls, env: Mapping[str, str]) -> "Settings":
        secret = env.get("JWT_SECRET", "")
        if len(secret.encode()) < MIN_SECRET_BYTES:
            raise SettingsError(f"JWT_SECRET must have at least {MIN_SECRET_BYTES} bytes")
        port = env.get("SMTP_PORT") or str(cls.smtp_port)
        if not port.isdigit():
            raise SettingsError("SMTP_PORT must be a number")
        return cls(
            jwt_secret=secret,
            database_url=env.get("DATABASE_URL") or None,
            clinical_url=env.get("CLINICAL_URL") or cls.clinical_url,
            smtp_host=env.get("SMTP_HOST") or cls.smtp_host,
            smtp_port=int(port),
            smtp_from=env.get("SMTP_FROM") or cls.smtp_from,
            timezone=env.get("REPORT_TIMEZONE") or cls.timezone,
        )
