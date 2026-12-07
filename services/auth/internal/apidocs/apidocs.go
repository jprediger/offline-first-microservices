// Package apidocs serve o OpenAPI do auth, lido pelo Scalar do gateway em /docs.
//
// O Go não gera OpenAPI a partir do net/http, então openapi.json é escrito à mão
// e embutido no binário. TestOpenAPIMatchesRoutes (cmd/server) falha se as rotas
// registradas e as do spec divergirem.
package apidocs

import (
	_ "embed"
	"net/http"
)

//go:embed openapi.json
var Spec []byte

// Handler responde GET /openapi.json.
func Handler(w http.ResponseWriter, _ *http.Request) {
	w.Header().Set("Content-Type", "application/json")
	_, _ = w.Write(Spec)
}
