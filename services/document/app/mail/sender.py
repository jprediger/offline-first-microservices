"""Envio de e-mail por SMTP (Mailpit no ambiente de desenvolvimento)."""

import logging
import smtplib
from dataclasses import dataclass
from email.message import EmailMessage
from typing import Protocol

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class Attachment:
    filename: str
    content: bytes
    content_type: str


class MailUnavailable(Exception):
    """Servidor SMTP fora do ar ou recusou a mensagem (503)."""


class MailSender(Protocol):
    def send(self, to: str, subject: str, body: str, attachment: Attachment) -> None: ...


class SmtpMailSender:
    def __init__(self, host: str, port: int, sender: str, timeout: float = 10.0) -> None:
        self._host = host
        self._port = port
        self._sender = sender
        self._timeout = timeout

    def send(self, to: str, subject: str, body: str, attachment: Attachment) -> None:
        msg = EmailMessage()
        msg["From"] = self._sender
        msg["To"] = to
        msg["Subject"] = subject
        msg.set_content(body)
        maintype, _, subtype = attachment.content_type.partition("/")
        msg.add_attachment(attachment.content, maintype=maintype, subtype=subtype, filename=attachment.filename)
        try:
            with smtplib.SMTP(self._host, self._port, timeout=self._timeout) as smtp:
                smtp.send_message(msg)
        except (OSError, smtplib.SMTPException) as e:
            raise MailUnavailable(f"smtp {self._host}:{self._port}: {e!r}") from e
