# Regras do projeto

## Documentação da API (Scalar) sempre atualizada

A documentação das rotas é a tela Scalar do gateway em `/docs`, que lê o OpenAPI de cada serviço ao vivo. Toda mudança numa rota HTTP (rota nova, removida ou renomeada, corpo, resposta, status de erro, autenticação) atualiza o OpenAPI **na mesma alteração**, nunca depois:

| Serviço | Onde fica o OpenAPI | O que atualizar |
|---|---|---|
| `auth` (Go) | `services/auth/internal/apidocs/openapi.json`, **escrito à mão** | O JSON inteiro: path, schemas, respostas e `security` (`[]` só em rota pública). Rotas novas entram em `apiRoutes` no `cmd/server/main.go`. |
| `clinical` (Java) | Gerado pelo springdoc a partir dos controllers e records (`/v3/api-docs`) | `@Tag`, `@Operation` e `@ApiResponse` (com `ref = OpenApiConfig.*` para os erros) no controller. Em GET com `@ApiResponse` de erro, declare também o `200`, senão ele some. Rota pública nova entra em `JwtFilter.PUBLIC_PATHS`. |
| `document` (Python) | Gerado pelo FastAPI (`/openapi.json`) | `tags`, `summary`, `description` e `responses` no decorator. Rota protegida usa `CurrentProfessional` (isso já declara o `bearerAuth`). |
| gateway | `gateway/docs/index.html` (lista de `sources` do Scalar) e `gateway/nginx.conf` (`/docs/openapi/*.json`) | Só se surgir um serviço novo. |

Textos de `summary`, `description` e tags ficam em português (a convenção de idioma do README vale aqui também).

Testes que barram a divergência. Rode os do serviço alterado:
- `auth`: `TestOpenAPIMatchesRoutes` compara as rotas registradas com o `openapi.json` e confere quais são públicas.
- `clinical`: `OpenApiDocsTest` confere spec público, snake_case nos schemas, 2xx e 401 em toda rota e só `/health` sem token.
- `document`: `tests/test_openapi.py` confere `bearerAuth` nas rotas protegidas e erro de validação como 400 (não 422).

Depois de mudar rotas, confira em `http://localhost/docs` (`docker compose up -d --build`).
