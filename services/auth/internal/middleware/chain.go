// Package middleware: elos da Chain of Responsibility do auth.
//
// Cada elo tem a forma func(http.Handler) http.Handler: faz a sua parte e chama
// o próximo, ou barra a requisição respondendo direto (ex.: 401 do RequireJWT).
// Ordem (docs/padroes-de-projeto.md §4): RequestID → AccessLog → JWT → rota.
package middleware

import "net/http"

// Middleware é um elo da cadeia.
type Middleware func(http.Handler) http.Handler

// Chain envolve h com os elos na ordem dada: o primeiro da lista é o mais externo,
// ou seja, o primeiro a ver a requisição.
func Chain(h http.Handler, links ...Middleware) http.Handler {
	for i := len(links) - 1; i >= 0; i-- {
		h = links[i](h)
	}
	return h
}
