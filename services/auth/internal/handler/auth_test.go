package handler

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"golang.org/x/crypto/bcrypt"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/repository"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

// fakeStore é o repositório em memória usado pelos testes dos handlers.
type fakeStore struct {
	byRegistration map[string]repository.Professional
	active         []repository.Professional
	err            error
}

func (f *fakeStore) FindByRegistration(_ context.Context, registration string) (repository.Professional, error) {
	if f.err != nil {
		return repository.Professional{}, f.err
	}
	p, ok := f.byRegistration[registration]
	if !ok {
		return repository.Professional{}, repository.ErrNotFound
	}
	return p, nil
}

func (f *fakeStore) ListActive(context.Context) ([]repository.Professional, error) {
	return f.active, f.err
}

const testPassword = "correct-horse"

func mustHash(t *testing.T, pw string) string {
	t.Helper()
	h, err := bcrypt.GenerateFromPassword([]byte(pw), bcrypt.MinCost)
	if err != nil {
		t.Fatal(err)
	}
	return string(h)
}

func newTestStore(t *testing.T) *fakeStore {
	email := "helena@medicalfield.local"
	hash := mustHash(t, testPassword)
	active := repository.Professional{
		ID: "11111111-1111-1111-1111-111111111111", Registration: "CRM12345", RegistrationType: "crm",
		Name: "Dra. Helena Martins", Email: &email, Role: "physician", PasswordHash: hash, Active: true,
	}
	inactive := repository.Professional{
		ID: "22222222-2222-2222-2222-222222222222", Registration: "COREN00000", RegistrationType: "coren",
		Name: "Enf. Inativo", Role: "nurse", PasswordHash: hash, Active: false,
	}
	return &fakeStore{byRegistration: map[string]repository.Professional{
		active.Registration:   active,
		inactive.Registration: inactive,
	}}
}

var testSecret = []byte("0123456789abcdef0123456789abcdef")

func TestLogin(t *testing.T) {
	cases := []struct {
		name        string
		body        string
		storeErr    error
		wantStatus  int
		wantError   string
		wantCompare int // quantas comparações bcrypt devem acontecer
	}{
		{"sucesso", `{"registration":"CRM12345","password":"` + testPassword + `"}`, nil, http.StatusOK, "", 1},
		{"registro em minúsculas", `{"registration":" crm12345 ","password":"` + testPassword + `"}`, nil, http.StatusOK, "", 1},
		{"senha errada", `{"registration":"CRM12345","password":"wrong"}`, nil, http.StatusUnauthorized, invalidCredentials, 1},
		{"registro com caractere de controle", `{"registration":"CRM\u0000","password":"x"}`, nil, http.StatusBadRequest, "", 0},
		{"registro longo demais", `{"registration":"` + strings.Repeat("A", maxRegistrationLen+1) + `","password":"x"}`, nil, http.StatusBadRequest, "", 0},
		{"registro inexistente", `{"registration":"CRM99999","password":"` + testPassword + `"}`, nil, http.StatusUnauthorized, invalidCredentials, 1},
		{"profissional inativo", `{"registration":"COREN00000","password":"` + testPassword + `"}`, nil, http.StatusUnauthorized, invalidCredentials, 1},
		{"JSON inválido", `{"registration":`, nil, http.StatusBadRequest, "", 0},
		{"campo de tipo errado", `{"registration":123,"password":"x"}`, nil, http.StatusBadRequest, "", 0},
		{"registro vazio", `{"registration":"  ","password":"x"}`, nil, http.StatusBadRequest, "", 0},
		{"senha vazia", `{"registration":"CRM12345","password":""}`, nil, http.StatusBadRequest, "", 0},
		{"corpo vazio", ``, nil, http.StatusBadRequest, "", 0},
		{"corpo grande demais", `{"registration":"CRM12345","password":"` + strings.Repeat("a", maxLoginBodyBytes) + `"}`, nil, http.StatusRequestEntityTooLarge, "", 0},
		{"erro no banco", `{"registration":"CRM12345","password":"x"}`, errors.New("db down"), http.StatusInternalServerError, "", 0},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			store := newTestStore(t)
			store.err = tc.storeErr
			tokens := token.NewManager(testSecret, 12*time.Hour)
			h := NewLogin(store, tokens)
			compares := 0
			h.compare = func(hash, pw []byte) error {
				compares++
				return bcrypt.CompareHashAndPassword(hash, pw)
			}

			req := httptest.NewRequest(http.MethodPost, "/auth/login", strings.NewReader(tc.body))
			rec := httptest.NewRecorder()
			h.ServeHTTP(rec, req)

			if rec.Code != tc.wantStatus {
				t.Fatalf("status = %d, quer %d (corpo %s)", rec.Code, tc.wantStatus, rec.Body.String())
			}
			if compares != tc.wantCompare {
				t.Fatalf("comparações bcrypt = %d, quer %d", compares, tc.wantCompare)
			}
			if ct := rec.Header().Get("Content-Type"); ct != "application/json" {
				t.Fatalf("Content-Type = %q", ct)
			}

			if tc.wantStatus != http.StatusOK {
				var body map[string]string
				if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil || body["error"] == "" {
					t.Fatalf("corpo de erro = %q", rec.Body.String())
				}
				if tc.wantError != "" && body["error"] != tc.wantError {
					t.Fatalf("error = %q, quer %q", body["error"], tc.wantError)
				}
				return
			}

			// Resposta com token não pode ficar em cache (RFC 6749 §5.1).
			if cc := rec.Header().Get("Cache-Control"); cc != "no-store" {
				t.Fatalf("Cache-Control = %q, quer no-store", cc)
			}

			var resp loginResponse
			if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
				t.Fatalf("decodificar: %v", err)
			}
			if resp.TokenType != "Bearer" || resp.ExpiresIn != int64((12*time.Hour).Seconds()) {
				t.Fatalf("resposta inesperada: %+v", resp)
			}
			if resp.Professional.Registration != "CRM12345" || resp.Professional.Role != "physician" ||
				resp.Professional.ID == "" || resp.Professional.Name == "" || resp.Professional.RegistrationType != "crm" {
				t.Fatalf("professional inesperado: %+v", resp.Professional)
			}
			claims, err := tokens.Validate(resp.AccessToken)
			if err != nil {
				t.Fatalf("token emitido inválido: %v", err)
			}
			if claims.Subject != "CRM12345" || claims.Role != "physician" {
				t.Fatalf("claims = %+v", claims)
			}
			// A senha e o hash nunca aparecem na resposta.
			if strings.Contains(rec.Body.String(), "password") {
				t.Fatalf("resposta vazou campo de senha: %s", rec.Body.String())
			}
		})
	}
}

func TestDummyHashIsValidBcrypt(t *testing.T) {
	cost, err := bcrypt.Cost(dummyHash)
	if err != nil {
		t.Fatalf("dummyHash inválido: %v", err)
	}
	if cost != bcrypt.DefaultCost {
		t.Fatalf("custo do dummyHash = %d, quer %d (igual ao seed)", cost, bcrypt.DefaultCost)
	}
}

func TestListProfessionals(t *testing.T) {
	email := "helena@medicalfield.local"
	store := &fakeStore{active: []repository.Professional{
		{ID: "1", Registration: "CRM12345", RegistrationType: "crm", Name: "A", Email: &email, Role: "physician", PasswordHash: "$2a$10$secret", Active: true},
		{ID: "2", Registration: "RES0001", RegistrationType: "rescuer", Name: "B", Role: "rescuer", PasswordHash: "$2a$10$secret", Active: true},
	}}

	rec := httptest.NewRecorder()
	NewProfessionals(store).ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/profissional", nil))

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d", rec.Code)
	}
	if strings.Contains(rec.Body.String(), "password") || strings.Contains(rec.Body.String(), "$2a$") {
		t.Fatalf("resposta vazou o hash: %s", rec.Body.String())
	}

	var got []map[string]any
	if err := json.Unmarshal(rec.Body.Bytes(), &got); err != nil {
		t.Fatalf("decodificar: %v", err)
	}
	if len(got) != 2 {
		t.Fatalf("itens = %d, quer 2", len(got))
	}
	for _, field := range []string{"id", "registration", "registration_type", "name", "email", "role", "active"} {
		if _, ok := got[0][field]; !ok {
			t.Fatalf("faltou o campo %q em %v", field, got[0])
		}
	}
	if got[0]["name"] != "A" || got[1]["email"] != nil {
		t.Fatalf("ordem ou e-mail nulo inesperados: %v", got)
	}
}

func TestListProfessionalsEmptyIsArray(t *testing.T) {
	rec := httptest.NewRecorder()
	NewProfessionals(&fakeStore{}).ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/profissional", nil))
	if rec.Code != http.StatusOK || strings.TrimSpace(rec.Body.String()) != "[]" {
		t.Fatalf("status %d, corpo %q", rec.Code, rec.Body.String())
	}
}

func TestListProfessionalsStoreError(t *testing.T) {
	rec := httptest.NewRecorder()
	NewProfessionals(&fakeStore{err: errors.New("db down")}).ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/profissional", nil))
	if rec.Code != http.StatusInternalServerError {
		t.Fatalf("status = %d", rec.Code)
	}
	if strings.Contains(rec.Body.String(), "db down") {
		t.Fatalf("detalhe interno vazou: %s", rec.Body.String())
	}
}
