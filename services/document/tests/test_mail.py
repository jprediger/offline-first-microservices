"""SmtpMailSender com smtplib.SMTP trocado por um falso."""

import smtplib

import pytest

from app.mail.sender import Attachment, MailUnavailable, SmtpMailSender


class FakeSMTP:
    instances: list["FakeSMTP"] = []
    fail_with: Exception | None = None

    def __init__(self, host, port, timeout=None):
        if FakeSMTP.fail_with is not None:
            raise FakeSMTP.fail_with
        self.host, self.port, self.timeout = host, port, timeout
        self.messages = []
        FakeSMTP.instances.append(self)

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False

    def send_message(self, msg):
        self.messages.append(msg)


@pytest.fixture(autouse=True)
def fake_smtp(monkeypatch):
    FakeSMTP.instances = []
    FakeSMTP.fail_with = None
    monkeypatch.setattr(smtplib, "SMTP", FakeSMTP)


def test_sends_message_with_pdf_attachment():
    sender = SmtpMailSender("mailpit", 1025, "fichas@medicalfield.local")
    sender.send(
        "familia@example.com",
        "Ficha de atendimento",
        "Segue a ficha em anexo.",
        Attachment("ficha-1.pdf", b"%PDF-1.4 fake", "application/pdf"),
    )

    [smtp] = FakeSMTP.instances
    assert (smtp.host, smtp.port) == ("mailpit", 1025)
    assert smtp.timeout is not None
    [msg] = smtp.messages
    assert msg["To"] == "familia@example.com"
    assert msg["From"] == "fichas@medicalfield.local"
    assert msg["Subject"] == "Ficha de atendimento"
    [part] = list(msg.iter_attachments())
    assert part.get_filename() == "ficha-1.pdf"
    assert part.get_content_type() == "application/pdf"
    assert part.get_content() == b"%PDF-1.4 fake"


@pytest.mark.parametrize("error", [ConnectionRefusedError(), smtplib.SMTPException("boom"), TimeoutError()])
def test_smtp_failure_is_mail_unavailable(error):
    FakeSMTP.fail_with = error
    sender = SmtpMailSender("mailpit", 1025, "fichas@medicalfield.local")
    with pytest.raises(MailUnavailable):
        sender.send("a@example.com", "s", "b", Attachment("f.pdf", b"x", "application/pdf"))
