package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/apidocs"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

type openAPISpec struct {
	Paths    map[string]map[string]openAPIOperation `json:"paths"`
	Security []map[string][]string                  `json:"security"`
}

type openAPIOperation struct {
	Security *[]map[string][]string `json:"security"` // nil: herda o global; vazio: rota pública
}

// O openapi.json é escrito à mão: este teste garante que ele não fica para trás.
// Toda rota registrada está no spec e vice-versa, e o que o spec diz ser público
// (security: []) é exatamente o que responde sem token.
func TestOpenAPIMatchesRoutes(t *testing.T) {
	var spec openAPISpec
	if err := json.Unmarshal(apidocs.Spec, &spec); err != nil {
		t.Fatalf("openapi.json inválido: %v", err)
	}
	if len(spec.Security) == 0 {
		t.Fatal("openapi.json sem security global (bearerAuth)")
	}

	public := map[string]bool{}
	var documented []string
	for path, ops := range spec.Paths {
		for method, op := range ops {
			pattern := strings.ToUpper(method) + " " + path
			documented = append(documented, pattern)
			public[pattern] = op.Security != nil && len(*op.Security) == 0
		}
	}

	tokens := token.NewManager([]byte("0123456789abcdef0123456789abcdef"), time.Hour)
	var registered []string
	for _, r := range apiRoutes(emptyStore{}, tokens) {
		registered = append(registered, r.pattern)
	}

	slices.Sort(documented)
	slices.Sort(registered)
	if !slices.Equal(documented, registered) {
		t.Fatalf("rotas e openapi.json divergem.\n  no código: %v\n  no spec:   %v\nAtualize services/auth/internal/apidocs/openapi.json.", registered, documented)
	}

	h := routes(emptyStore{}, tokens, &memorySink{})
	for _, pattern := range registered {
		method, path, _ := strings.Cut(pattern, " ")
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, httptest.NewRequest(method, path, strings.NewReader("{}")))
		gotPublic := rec.Code != http.StatusUnauthorized || rec.Header().Get("WWW-Authenticate") == ""
		if gotPublic != public[pattern] {
			t.Errorf("%s: no spec público=%t, sem token respondeu %d", pattern, public[pattern], rec.Code)
		}
	}
}

func TestOpenAPIServed(t *testing.T) {
	tokens := token.NewManager([]byte("0123456789abcdef0123456789abcdef"), time.Hour)
	rec := httptest.NewRecorder()
	routes(emptyStore{}, tokens, &memorySink{}).ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/openapi.json", nil))

	if rec.Code != http.StatusOK || rec.Header().Get("Content-Type") != "application/json" {
		t.Fatalf("GET /openapi.json: status %d, Content-Type %q", rec.Code, rec.Header().Get("Content-Type"))
	}
	if !json.Valid(rec.Body.Bytes()) {
		t.Fatal("GET /openapi.json não devolveu JSON válido")
	}
}
