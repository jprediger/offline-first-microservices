package middleware

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

var secret = []byte("0123456789abcdef0123456789abcdef")

func TestRequireJWT(t *testing.T) {
	tokens := token.NewManager(secret, time.Hour)
	valid, _, err := tokens.Issue(token.Subject{Registration: "CRM12345", Role: "physician", Name: "Dra. Helena", RegistrationType: "crm"})
	if err != nil {
		t.Fatalf("Issue: %v", err)
	}
	forged, _, _ := token.NewManager([]byte("ffffffffffffffffffffffffffffffff"), time.Hour).Issue(token.Subject{Registration: "CRM12345"})

	cases := []struct {
		name       string
		header     string
		wantStatus int
	}{
		{"sem header", "", http.StatusUnauthorized},
		{"esquema errado", "Basic " + valid, http.StatusUnauthorized},
		{"bearer vazio", "Bearer ", http.StatusUnauthorized},
		{"token lixo", "Bearer abc.def.ghi", http.StatusUnauthorized},
		{"assinatura errada", "Bearer " + forged, http.StatusUnauthorized},
		{"token válido", "Bearer " + valid, http.StatusOK},
		{"esquema minúsculo", "bearer " + valid, http.StatusOK},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			var got *token.Claims
			next := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				got, _ = ClaimsFrom(r.Context())
				w.WriteHeader(http.StatusOK)
			})

			req := httptest.NewRequest(http.MethodGet, "/profissional", nil)
			if tc.header != "" {
				req.Header.Set("Authorization", tc.header)
			}
			rec := httptest.NewRecorder()
			RequireJWT(tokens)(next).ServeHTTP(rec, req)

			if rec.Code != tc.wantStatus {
				t.Fatalf("status = %d, quer %d", rec.Code, tc.wantStatus)
			}
			if tc.wantStatus == http.StatusOK {
				if got == nil || got.Subject != "CRM12345" || got.Role != "physician" {
					t.Fatalf("claims no contexto = %+v", got)
				}
				return
			}
			// Barrado: o próximo elo não roda e a resposta é JSON.
			if got != nil {
				t.Fatal("o próximo handler não deveria ter rodado")
			}
			if ct := rec.Header().Get("Content-Type"); ct != "application/json" {
				t.Fatalf("Content-Type = %q", ct)
			}
			if rec.Header().Get("WWW-Authenticate") == "" {
				t.Fatal("faltou WWW-Authenticate")
			}
			var body map[string]string
			if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil || body["error"] == "" {
				t.Fatalf("corpo = %q", rec.Body.String())
			}
		})
	}
}

func TestClaimsFromEmptyContext(t *testing.T) {
	req := httptest.NewRequest(http.MethodGet, "/", nil)
	if c, ok := ClaimsFrom(req.Context()); ok || c != nil {
		t.Fatalf("esperava nada, veio %+v", c)
	}
}

// Um elo externo (o AccessLog) precisa enxergar o profissional autenticado
// por um elo interno, depois que a requisição volta pela cadeia.
func TestOuterLinkSeesClaimsSetByRequireJWT(t *testing.T) {
	tokens := token.NewManager(secret, time.Hour)
	valid, _, err := tokens.Issue(token.Subject{Registration: "CRM12345", Role: "physician"})
	if err != nil {
		t.Fatalf("Issue: %v", err)
	}

	var seenAfter string
	outer := func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			ctx, info := WithAuthInfo(r.Context())
			next.ServeHTTP(w, r.WithContext(ctx))
			seenAfter = info.ProfessionalID() // lido na volta, como o AccessLog fará
		})
	}
	ok := http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusOK) })
	h := Chain(RequireJWT(tokens)(ok), outer)

	req := httptest.NewRequest(http.MethodGet, "/profissional", nil)
	req.Header.Set("Authorization", "Bearer "+valid)
	h.ServeHTTP(httptest.NewRecorder(), req)

	if seenAfter != "CRM12345" {
		t.Fatalf("elo externo viu professional_id = %q, quer CRM12345", seenAfter)
	}
}

func TestAuthInfoEmptyWhenUnauthenticated(t *testing.T) {
	tokens := token.NewManager(secret, time.Hour)
	var seenAfter = "unset"
	outer := func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			ctx, info := WithAuthInfo(r.Context())
			next.ServeHTTP(w, r.WithContext(ctx))
			seenAfter = info.ProfessionalID()
		})
	}
	ok := http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusOK) })
	rec := httptest.NewRecorder()
	Chain(RequireJWT(tokens)(ok), outer).ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/profissional", nil))

	if rec.Code != http.StatusUnauthorized || seenAfter != "" {
		t.Fatalf("status %d, professional_id %q; quer 401 e vazio (vai como null no log)", rec.Code, seenAfter)
	}
}

func TestChainOrder(t *testing.T) {
	var order []string
	mark := func(name string) func(http.Handler) http.Handler {
		return func(next http.Handler) http.Handler {
			return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				order = append(order, name)
				next.ServeHTTP(w, r)
			})
		}
	}
	final := http.HandlerFunc(func(http.ResponseWriter, *http.Request) { order = append(order, "route") })

	Chain(final, mark("first"), mark("second")).ServeHTTP(httptest.NewRecorder(), httptest.NewRequest(http.MethodGet, "/", nil))

	want := []string{"first", "second", "route"}
	if len(order) != len(want) {
		t.Fatalf("ordem = %v, quer %v", order, want)
	}
	for i := range want {
		if order[i] != want[i] {
			t.Fatalf("ordem = %v, quer %v", order, want)
		}
	}
}
