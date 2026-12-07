package handler

import (
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"strings"
	"unicode"

	"golang.org/x/crypto/bcrypt"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/httpjson"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/repository"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

// maxLoginBodyBytes limita o corpo do login: registro + senha cabem com folga.
const maxLoginBodyBytes = 4 << 10

// maxRegistrationLen limita o registro (CRM, COREN, ID de socorrista) antes de ir ao banco.
const maxRegistrationLen = 32

// invalidCredentials é a mesma mensagem para registro inexistente, senha errada
// e profissional inativo: a resposta não revela quais registros existem.
const invalidCredentials = "invalid registration or password"

// dummyHash é um bcrypt fixo (custo 10, igual ao seed) de um valor aleatório
// descartado. Quando o registro não existe, a senha é comparada contra ele para
// o tempo de resposta ser parecido com o de uma senha errada.
var dummyHash = []byte("$2a$10$v/rrw.F2O3XRWrS9/KbS9evGfKbYSIwxeMVZgk3VPPANO47vyiNCa")

type loginRequest struct {
	Registration string `json:"registration"`
	Password     string `json:"password"`
}

type loginProfessional struct {
	ID               string `json:"id"`
	Registration     string `json:"registration"`
	RegistrationType string `json:"registration_type"`
	Name             string `json:"name"`
	Role             string `json:"role"`
}

type loginResponse struct {
	AccessToken  string            `json:"access_token"`
	TokenType    string            `json:"token_type"`
	ExpiresIn    int64             `json:"expires_in"`
	Professional loginProfessional `json:"professional"`
}

// Login atende POST /auth/login.
type Login struct {
	store   ProfessionalStore
	tokens  TokenIssuer
	compare func(hash, password []byte) error // trocável nos testes
}

// NewLogin cria o handler de login.
func NewLogin(store ProfessionalStore, tokens TokenIssuer) *Login {
	return &Login{store: store, tokens: tokens, compare: bcrypt.CompareHashAndPassword}
}

func (h *Login) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, maxLoginBodyBytes)
	var req loginRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		var tooLarge *http.MaxBytesError
		if errors.As(err, &tooLarge) {
			httpjson.Error(w, http.StatusRequestEntityTooLarge, "request body too large")
			return
		}
		httpjson.Error(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	// Registros são guardados em maiúsculas (CRM12345): "crm12345" também entra.
	req.Registration = strings.ToUpper(strings.TrimSpace(req.Registration))
	if req.Registration == "" || req.Password == "" {
		httpjson.Error(w, http.StatusBadRequest, "registration and password are required")
		return
	}
	// Barra o que o banco recusaria (ex.: NUL) antes da consulta, senão viraria 500.
	if len(req.Registration) > maxRegistrationLen || strings.IndexFunc(req.Registration, unicode.IsControl) >= 0 {
		httpjson.Error(w, http.StatusBadRequest, "invalid registration")
		return
	}

	p, err := h.store.FindByRegistration(r.Context(), req.Registration)
	switch {
	case errors.Is(err, repository.ErrNotFound):
		_ = h.compare(dummyHash, []byte(req.Password)) // só para gastar o mesmo tempo
		httpjson.Error(w, http.StatusUnauthorized, invalidCredentials)
		return
	case err != nil:
		slog.ErrorContext(r.Context(), "login: falha ao buscar profissional", "err", err)
		httpjson.Error(w, http.StatusInternalServerError, "internal error")
		return
	}

	// A senha é conferida antes do "active" para o inativo custar o mesmo tempo.
	if h.compare([]byte(p.PasswordHash), []byte(req.Password)) != nil || !p.Active {
		httpjson.Error(w, http.StatusUnauthorized, invalidCredentials)
		return
	}

	raw, _, err := h.tokens.Issue(token.Subject{
		Registration:     p.Registration,
		RegistrationType: p.RegistrationType,
		Name:             p.Name,
		Role:             p.Role,
	})
	if err != nil {
		slog.ErrorContext(r.Context(), "login: falha ao emitir token", "err", err)
		httpjson.Error(w, http.StatusInternalServerError, "internal error")
		return
	}

	// Resposta com token não pode ficar em cache (RFC 6749 §5.1).
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Pragma", "no-cache")
	httpjson.Write(w, http.StatusOK, loginResponse{
		AccessToken: raw,
		TokenType:   "Bearer",
		ExpiresIn:   int64(h.tokens.TTL().Seconds()),
		Professional: loginProfessional{
			ID:               p.ID,
			Registration:     p.Registration,
			RegistrationType: p.RegistrationType,
			Name:             p.Name,
			Role:             p.Role,
		},
	})
}
