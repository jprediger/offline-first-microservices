# Contexto de build: raiz do repositório (precisa de proto/ para gerar o cliente gRPC no E6).
FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app

COPY services/document/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY proto/ /proto/
# E6: RUN python -m grpc_tools.protoc -I /proto --python_out=app/grpc_client/generated \
#         --grpc_python_out=app/grpc_client/generated /proto/clinical.proto
COPY services/document/app ./app

RUN useradd --create-home app
USER app
EXPOSE 8000
CMD ["uvicorn", "app.main:app_from_env", "--factory", "--host", "0.0.0.0", "--port", "8000", "--proxy-headers"]
