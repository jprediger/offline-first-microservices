package main

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/audit"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/middleware"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/repository"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

type emptyStore struct{}

func (emptyStore) FindByRegistration(context.Context, string) (repository.Professional, error) {
	return repository.Professional{}, repository.ErrNotFound
}
func (emptyStore) ListActive(context.Context) ([]repository.Professional, error) { return nil, nil }

type memorySink struct {
	mu      sync.Mutex
	entries []audit.Entry
}

func (m *memorySink) Write(_ context.Context, e audit.Entry) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.entries = append(m.entries, e)
}

// Confere a composição: quais rotas são públicas, quais passam pelo elo JWT,
// e que toda requisição (inclusive 401 e 405) chega à auditoria com request_id.
func TestRoutes(t *testing.T) {
	tokens := token.NewManager([]byte("0123456789abcdef0123456789abcdef"), time.Hour)
	valid, _, _ := tokens.Issue(token.Subject{Registration: "CRM12345", Role: "physician"})

	cases := []struct {
		method, path, auth, body string
		want                     int
		wantProf                 string
	}{
		{http.MethodGet, "/health", "", "", http.StatusOK, ""},
		{http.MethodGet, "/profissional", "", "", http.StatusUnauthorized, ""},
		{http.MethodGet, "/profissional", "Bearer " + valid, "", http.StatusOK, "CRM12345"},
		{http.MethodPost, "/auth/login", "", `{"registration":"X","password":"y"}`, http.StatusUnauthorized, ""},
		{http.MethodGet, "/auth/login", "", "", http.StatusMethodNotAllowed, ""},
	}
	for _, tc := range cases {
		sink := &memorySink{}
		h := routes(emptyStore{}, tokens, sink)
		req := httptest.NewRequest(tc.method, tc.path, strings.NewReader(tc.body))
		if tc.auth != "" {
			req.Header.Set("Authorization", tc.auth)
		}
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, req)
		if rec.Code != tc.want {
			t.Errorf("%s %s (auth=%t): status %d, quer %d", tc.method, tc.path, tc.auth != "", rec.Code, tc.want)
		}
		if len(sink.entries) != 1 {
			t.Fatalf("%s %s: entradas de auditoria = %d, quer 1", tc.method, tc.path, len(sink.entries))
		}
		e := sink.entries[0]
		if e.Service != "auth" || e.Status != tc.want || e.ProfessionalID != tc.wantProf || e.Route != tc.path {
			t.Errorf("%s %s: entrada %+v", tc.method, tc.path, e)
		}
		if e.RequestID == "" || rec.Header().Get(middleware.RequestIDHeader) != e.RequestID {
			t.Errorf("%s %s: request_id %q, header %q", tc.method, tc.path, e.RequestID, rec.Header().Get(middleware.RequestIDHeader))
		}
	}
}
