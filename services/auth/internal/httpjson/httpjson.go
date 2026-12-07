// Package httpjson: respostas JSON padronizadas, inclusive as de erro ({"error": "..."}).
package httpjson

import (
	"encoding/json"
	"net/http"
)

// Write serializa v como JSON com o status informado.
func Write(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

// Error responde {"error": msg}. A mensagem deve ser genérica: nunca detalhes internos.
func Error(w http.ResponseWriter, status int, msg string) {
	Write(w, status, map[string]string{"error": msg})
}
