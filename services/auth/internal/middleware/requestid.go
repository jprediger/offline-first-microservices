// Package middleware: elos da Chain of Responsibility do auth.
//
// Cada elo recebe o próximo handler (next) e devolve um handler novo, que faz a
// sua parte e chama next.ServeHTTP, ou barra a requisição respondendo direto
// (ex.: 401 do RequireJWT). A montagem fica em routes(), no cmd/server/main.go.
// Ordem (docs/padroes-de-projeto.md §4): RequestID → AccessLog → JWT → rota.
package middleware

import (
	"context"
	"crypto/rand"
	"fmt"
	"net/http"
)

// RequestIDHeader é o header de correlação, lido do gateway e devolvido na resposta.
const RequestIDHeader = "X-Request-ID"

// maxRequestIDLen limita o tamanho do request_id aceito de fora.
const maxRequestIDLen = 128

type requestIDKey struct{}

// RequestID é o primeiro elo: reaproveita o X-Request-ID recebido (o gateway sempre
// manda um) ou gera um UUID v4, guarda no contexto e devolve no header da resposta.
func RequestID(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		id := r.Header.Get(RequestIDHeader)
		if !validRequestID(id) {
			id = newUUID()
		}
		w.Header().Set(RequestIDHeader, id)
		next.ServeHTTP(w, r.WithContext(context.WithValue(r.Context(), requestIDKey{}, id)))
	})
}

// RequestIDFrom devolve o request_id da requisição, ou "" fora da cadeia.
func RequestIDFrom(ctx context.Context) string {
	id, _ := ctx.Value(requestIDKey{}).(string)
	return id
}

// validRequestID aceita só caracteres seguros para log e header: o valor vem de fora.
func validRequestID(id string) bool {
	if id == "" || len(id) > maxRequestIDLen {
		return false
	}
	for _, c := range id {
		ok := c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' ||
			c == '-' || c == '_' || c == '.' || c == ':'
		if !ok {
			return false
		}
	}
	return true
}

// newUUID gera um UUID v4 (RFC 9562) sem dependência externa.
func newUUID() string {
	var b [16]byte
	_, _ = rand.Read(b[:]) // crypto/rand.Read não falha (Go 1.24+)
	b[6] = b[6]&0x0f | 0x40
	b[8] = b[8]&0x3f | 0x80
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[0:4], b[4:6], b[6:8], b[8:10], b[10:16])
}
