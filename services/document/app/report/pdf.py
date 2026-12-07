"""Ficha de atendimento em PDF (ReportLab), com rótulos em português.

Os horários vêm em UTC do clinical e saem no fuso configurado (America/Sao_Paulo).
"""

import datetime as dt
import io
from collections.abc import Iterable
from decimal import Decimal
from xml.sax.saxutils import escape
from zoneinfo import ZoneInfo

from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import mm
from reportlab.platypus import LongTable, Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle

from app.clinical_client.port import EncounterDetails, MedicalHistory, PatientInfo

SEX = {"male": "Masculino", "female": "Feminino", "unknown": "Não informado"}
TRIAGE_PROTOCOL = {"manchester": "Manchester", "start": "START"}
TRIAGE_COLOR = {
    "red": "Vermelho",
    "orange": "Laranja",
    "yellow": "Amarelo",
    "green": "Verde",
    "blue": "Azul",
    "black": "Preto",
}
ROUTE = {
    "intravenous": "Intravenosa",
    "intramuscular": "Intramuscular",
    "subcutaneous": "Subcutânea",
    "oral": "Oral",
    "sublingual": "Sublingual",
    "intraosseous": "Intraóssea",
    "inhalation": "Inalatória",
    "intranasal": "Intranasal",
    "topical": "Tópica",
    "rectal": "Retal",
}
DOSE_UNIT = {"IU": "UI", "drops": "gotas", "puffs": "jatos"}

EMPTY = "—"

_styles = getSampleStyleSheet()
_title = _styles["Title"]
_h2 = _styles["Heading2"]
_body = _styles["BodyText"]
_small = ParagraphStyle("small", parent=_body, fontSize=8, leading=10)
_GRID = TableStyle(
    [
        ("GRID", (0, 0), (-1, -1), 0.4, colors.grey),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#eeeeee")),
    ]
)
_FIELDS = TableStyle(
    [
        ("GRID", (0, 0), (-1, -1), 0.4, colors.grey),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("BACKGROUND", (0, 0), (0, -1), colors.HexColor("#eeeeee")),
    ]
)


def render_encounter(d: EncounterDetails, tz: ZoneInfo) -> bytes:
    buf = io.BytesIO()
    doc = SimpleDocTemplate(
        buf,
        pagesize=A4,
        leftMargin=15 * mm,
        rightMargin=15 * mm,
        topMargin=15 * mm,
        bottomMargin=15 * mm,
        title=f"Ficha de atendimento {d.id}",
        author="medicalfield",
    )
    story = [
        Paragraph("Ficha de atendimento", _title),
        Paragraph(f"Atendimento {d.id}", _small),
        Spacer(1, 4 * mm),
        Paragraph("Atendimento", _h2),
        _fields(
            [
                ("Início", _when(d.started_at, tz)),
                ("Profissional", d.professional_id),
                ("Local", d.location),
                ("Coordenadas", _coords(d.latitude, d.longitude)),
                ("Queixa principal", d.chief_complaint),
                ("Triagem", _triage(d.triage_protocol, d.triage_color)),
                ("Destino", d.destination),
                ("Observações", d.notes),
                ("Corrige o atendimento", str(d.corrects_id) if d.corrects_id else None),
            ]
        ),
        Paragraph("Paciente", _h2),
        _fields(_patient_rows(d.patient)),
        Paragraph("Prontuário", _h2),
        *_record(d.medical_record),
        Paragraph("Sinais vitais e avaliações", _h2),
        _assessments(d, tz),
        Paragraph("Medicações administradas", _h2),
        _medications(d, tz),
    ]
    doc.build(story)
    return buf.getvalue()


def _patient_rows(p: PatientInfo) -> list[tuple[str, str | None]]:
    if p.birth_date is not None:
        birth = p.birth_date.strftime("%d/%m/%Y")
    elif p.estimated_age is not None:
        birth = f"Idade estimada: {p.estimated_age} anos"
    else:
        birth = None
    emergency = " · ".join(x for x in (p.emergency_contact_name, p.emergency_contact_phone) if x) or None
    return [
        ("Nome", p.name or "Não identificado"),
        ("Nascimento", birth),
        ("Sexo", SEX.get(p.sex or "", p.sex)),
        ("CPF", p.cpf),
        ("CNS", p.cns),
        ("Telefone", p.phone),
        ("E-mail", p.email),
        ("Contato de emergência", emergency),
    ]


def _record(r: MedicalHistory | None) -> list:
    if r is None:
        return [Paragraph("Sem prontuário cadastrado.", _body)]
    return [
        _fields(
            [
                ("Tipo sanguíneo", r.blood_type),
                ("Alergias", _list(r.allergies)),
                ("Comorbidades", _list(r.comorbidities)),
                ("Medicações contínuas", _list(r.continuous_medications)),
                ("Observações", r.notes),
            ]
        )
    ]


def _assessments(d: EncounterDetails, tz: ZoneInfo):
    if not d.assessments:
        return Paragraph("Nenhuma avaliação registrada.", _body)
    header = ["Horário", "PA", "FC", "FR", "SpO2", "Temp.", "Glic.", "Dor", "Glasgow", "Prof."]
    rows = [
        [
            _when(a.measured_at, tz),
            f"{a.systolic_bp}/{a.diastolic_bp}" if a.systolic_bp is not None and a.diastolic_bp is not None else EMPTY,
            _num(a.heart_rate),
            _num(a.respiratory_rate),
            f"{a.spo2}%" if a.spo2 is not None else EMPTY,
            f"{_dec(a.temperature)} °C" if a.temperature is not None else EMPTY,
            _num(a.blood_glucose),
            _num(a.pain_score),
            _glasgow(a.glasgow_total, a.glasgow_eye, a.glasgow_verbal, a.glasgow_motor),
            a.professional_id,
        ]
        for a in d.assessments
    ]
    return _table(header, rows, [30, 18, 11, 11, 13, 17, 13, 10, 28, 29])


def _medications(d: EncounterDetails, tz: ZoneInfo):
    if not d.medications:
        return Paragraph("Nenhuma medicação registrada.", _body)
    header = ["Horário", "Medicação", "Dose", "Via", "Prof.", "Obs."]
    rows = [
        [
            _when(m.administered_at, tz),
            m.medication_name,
            f"{_dec(m.dose)} {DOSE_UNIT.get(m.dose_unit or '', m.dose_unit or '')}".strip() if m.dose is not None else EMPTY,
            ROUTE.get(m.route or "", m.route) or EMPTY,
            m.professional_id,
            m.notes or EMPTY,
        ]
        for m in d.medications
    ]
    return _table(header, rows, [30, 45, 20, 25, 25, 35])


def _fields(rows: Iterable[tuple[str, str | None]]) -> Table:
    data = [[Paragraph(f"<b>{escape(label)}</b>", _small), _p(value)] for label, value in rows]
    table = Table(data, colWidths=[45 * mm, 135 * mm])
    table.setStyle(_FIELDS)
    return table


def _table(header: list[str], rows: list[list[str]], widths_mm: list[int]) -> LongTable:
    data = [[Paragraph(f"<b>{escape(h)}</b>", _small) for h in header]] + [[_p(c) for c in row] for row in rows]
    table = LongTable(data, colWidths=[w * mm for w in widths_mm], repeatRows=1)
    table.setStyle(_GRID)
    return table


def _p(value: str | None) -> Paragraph:
    # escape: texto livre do atendimento não pode virar marcação do ReportLab.
    return Paragraph(escape(value) if value else EMPTY, _small)


def _when(ts: dt.datetime, tz: ZoneInfo) -> str:
    return ts.astimezone(tz).strftime("%d/%m/%Y %H:%M")


def _triage(protocol: str | None, color: str | None) -> str | None:
    if not protocol and not color:
        return None
    parts = [TRIAGE_PROTOCOL.get(protocol or "", protocol), TRIAGE_COLOR.get(color or "", color)]
    return " · ".join(p for p in parts if p)


def _coords(lat: Decimal | None, lon: Decimal | None) -> str | None:
    return f"{lat}, {lon}" if lat is not None and lon is not None else None


def _glasgow(total: int | None, eye: int | None, verbal: int | None, motor: int | None) -> str:
    if total is None:
        return EMPTY
    if None in (eye, verbal, motor):
        return str(total)
    return f"{total} (O{eye} V{verbal} M{motor})"


def _list(items: tuple[str, ...]) -> str:
    return ", ".join(items) if items else "Nenhuma"


def _num(value: int | None) -> str:
    return EMPTY if value is None else str(value)


def _dec(value: Decimal | None) -> str:
    # Formato brasileiro: 36,8 em vez de 36.8.
    return EMPTY if value is None else format(value.normalize(), "f").replace(".", ",")
