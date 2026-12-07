package middleware

import (
	"context"
	"net/http"
	"strings"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/httpjson"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

// TokenValidator é o que o RequireJWT precisa do pacote token.
type TokenValidator interface {
	Validate(raw string) (*token.Claims, error)
}

type authInfoKey struct{}

// AuthInfo guarda o profissional autenticado da requisição.
//
// É um ponteiro mutável de propósito: um elo externo (o AccessLog) cria o
// AuthInfo com WithAuthInfo antes de chamar o próximo, o RequireJWT (interno)
// preenche os claims e, quando a requisição volta pela cadeia, o elo externo
// lê ProfessionalID para gravar na auditoria. Um context.WithValue criado no elo
// interno não seria visto pelo externo.
type AuthInfo struct {
	claims *token.Claims
}

// ProfessionalID devolve o registro do profissional, ou "" se a requisição não
// foi autenticada (vai como null no access_log).
func (a *AuthInfo) ProfessionalID() string {
	if a == nil || a.claims == nil {
		return ""
	}
	return a.claims.Subject
}

// WithAuthInfo põe um AuthInfo vazio no contexto, ou reaproveita o que já existe.
func WithAuthInfo(ctx context.Context) (context.Context, *AuthInfo) {
	if info, ok := ctx.Value(authInfoKey{}).(*AuthInfo); ok {
		return ctx, info
	}
	info := &AuthInfo{}
	return context.WithValue(ctx, authInfoKey{}, info), info
}

// RequireJWT é o elo que exige "Authorization: Bearer <jwt>" válido antes de next.
// Sem token ou com token inválido, barra com 401 e next não roda; senão grava os
// claims no AuthInfo do contexto (lidos com ClaimsFrom) e passa adiante.
func RequireJWT(v TokenValidator, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, ok := bearerToken(r.Header.Get("Authorization"))
		if !ok {
			unauthorized(w, "missing bearer token")
			return // barra: next não roda
		}
		claims, err := v.Validate(raw)
		if err != nil {
			unauthorized(w, "invalid or expired token")
			return // barra: next não roda
		}
		ctx, info := WithAuthInfo(r.Context())
		info.claims = claims
		next.ServeHTTP(w, r.WithContext(ctx)) // passa adiante
	})
}

// ClaimsFrom devolve os claims gravados pelo RequireJWT, se houver.
func ClaimsFrom(ctx context.Context) (*token.Claims, bool) {
	info, ok := ctx.Value(authInfoKey{}).(*AuthInfo)
	if !ok || info.claims == nil {
		return nil, false
	}
	return info.claims, true
}

// bearerToken extrai o token do header; o esquema é case-insensitive (RFC 6750).
func bearerToken(header string) (string, bool) {
	scheme, raw, found := strings.Cut(header, " ")
	if !found || !strings.EqualFold(scheme, "Bearer") {
		return "", false
	}
	raw = strings.TrimSpace(raw)
	return raw, raw != ""
}

func unauthorized(w http.ResponseWriter, msg string) {
	w.Header().Set("WWW-Authenticate", `Bearer realm="medicalfield"`)
	httpjson.Error(w, http.StatusUnauthorized, msg)
}
