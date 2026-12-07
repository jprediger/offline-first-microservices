"""Geração do PDF da ficha (texto conferido com pypdf)."""

import io
from zoneinfo import ZoneInfo

from pypdf import PdfReader

from app.report.pdf import render_encounter
from tests.conftest import sample_details

TZ = ZoneInfo("America/Sao_Paulo")


def text_of(pdf: bytes) -> str:
    reader = PdfReader(io.BytesIO(pdf))
    return "\n".join(page.extract_text() for page in reader.pages)


def test_renders_a_pdf_with_the_encounter_data():
    pdf = render_encounter(sample_details(), TZ)
    assert pdf.startswith(b"%PDF")

    text = text_of(pdf)
    assert "Ficha de atendimento" in text
    assert "Marcos Pereira" in text
    assert "07/12/2026 10:00" in text  # 13:00 UTC no fuso de Brasília
    assert "Dor torácica" in text
    assert "Laranja" in text  # cor da triagem traduzida
    assert "150/95" in text  # pressão arterial
    assert "AAS 100 mg" in text
    assert "dipirona" in text
    assert "O+" in text
    assert "Hospital Bruno Born" in text


def test_renders_without_medical_record_and_optional_fields():
    text = text_of(render_encounter(sample_details(email=None, with_record=False), TZ))
    assert "Marcos Pereira" in text
    assert "Sem prontuário cadastrado" in text


def test_long_lists_span_more_than_one_page():
    details = sample_details()
    many = details.assessments * 80
    details = details.__class__(**{**details.__dict__, "assessments": many})
    reader = PdfReader(io.BytesIO(render_encounter(details, TZ)))
    assert len(reader.pages) > 1
