"""Serviço document: ficha de atendimento (PDF), e-mail e logs gerados offline."""

from fastapi import FastAPI

app = FastAPI(title="document", version="0.1.0")

# E3: @app.middleware("http") de access log + validação de JWT
# E7: rotas /ficha/{id}/pdf, /ficha/{id}/email e /log


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "document"}
