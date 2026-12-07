// Package repository: acesso ao schema auth.
package repository

import "errors"

// ErrNotFound indica que nenhum profissional tem o registro procurado.
var ErrNotFound = errors.New("professional not found")

// Professional espelha a tabela auth.professional.
// PasswordHash nunca deve sair numa resposta HTTP: os handlers usam DTOs próprios.
type Professional struct {
	ID               string
	Registration     string
	RegistrationType string
	Name             string
	Email            *string // coluna opcional
	Role             string
	PasswordHash     string
	Active           bool
}
