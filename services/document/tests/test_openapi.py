"""O /openapi.json lido pelo Scalar do gateway descreve o serviço como ele responde."""

from fastapi.testclient import TestClient

PUBLIC = {("get", "/health")}


def _operations(spec: dict):
    for path, item in spec["paths"].items():
        for method, op in item.items():
            yield method, path, op


def test_openapi_is_public_and_points_to_gateway(client: TestClient):
    res = client.get("/openapi.json")
    assert res.status_code == 200
    spec = res.json()
    assert spec["servers"] == [{"url": "/", "description": "API Gateway"}]
    assert spec["components"]["securitySchemes"]["bearerAuth"]["scheme"] == "bearer"


def test_only_health_is_public(client: TestClient):
    spec = client.get("/openapi.json").json()
    for method, path, op in _operations(spec):
        secured = op.get("security") == [{"bearerAuth": []}]
        assert secured != ((method, path) in PUBLIC), f"{method.upper()} {path}: security = {op.get('security')}"
        # Toda rota documentada como protegida barra sem token.
        if secured:
            assert client.request(method, path.replace("{encounter_id}", "00000000-0000-0000-0000-000000000000")).status_code == 401


def test_validation_documented_as_400_not_422(client: TestClient):
    spec = client.get("/openapi.json").json()
    for method, path, op in _operations(spec):
        assert "422" not in op["responses"], f"{method.upper()} {path}"
    assert "HTTPValidationError" not in spec["components"]["schemas"]
    assert "400" in spec["paths"]["/ficha/{encounter_id}/pdf"]["get"]["responses"]


def test_builtin_doc_uis_are_disabled(client: TestClient):
    # A UI é o Scalar do gateway; o serviço não expõe Swagger UI nem ReDoc.
    assert client.get("/docs").status_code == 404
    assert client.get("/redoc").status_code == 404


def test_e7_routes_document_their_errors(client: TestClient):
    paths = client.get("/openapi.json").json()["paths"]
    expected = {
        ("get", "/ficha/{encounter_id}/pdf"): {"200", "400", "401", "404", "503"},
        ("post", "/ficha/{encounter_id}/email"): {"200", "400", "401", "404", "503"},
        ("post", "/log"): {"200", "400", "401", "503"},
        ("get", "/log"): {"200", "400", "401", "503"},
    }
    for (method, path), codes in expected.items():
        op = paths[path][method]
        assert set(op["responses"]) == codes, f"{method.upper()} {path}: {sorted(op['responses'])}"
        assert op["summary"] and op["description"], f"{method.upper()} {path}"
    assert "application/pdf" in paths["/ficha/{encounter_id}/pdf"]["get"]["responses"]["200"]["content"]
