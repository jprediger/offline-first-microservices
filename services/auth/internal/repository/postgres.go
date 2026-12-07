package repository

import (
	"context"
	"errors"
	"fmt"

	"github.com/jackc/pgx/v5"
)

// DBTX é o mínimo do pgx que o repositório usa. *pgxpool.Pool e pgx.Tx satisfazem,
// o que permite rodar os testes de integração dentro de uma transação desfeita.
type DBTX interface {
	Query(ctx context.Context, sql string, args ...any) (pgx.Rows, error)
	QueryRow(ctx context.Context, sql string, args ...any) pgx.Row
}

// Postgres implementa o acesso a auth.professional com pgx.
type Postgres struct {
	db DBTX
}

// NewPostgres cria o repositório sobre um pool (ou transação) do pgx.
func NewPostgres(db DBTX) *Postgres {
	return &Postgres{db: db}
}

// Colunas na ordem de scanProfessional. id::text evita depender do tipo uuid no Go.
const professionalColumns = `id::text, registration, registration_type, name, email, role, password_hash, active`

// FindByRegistration busca pelo registro, ativo ou não (quem decide é o handler).
func (r *Postgres) FindByRegistration(ctx context.Context, registration string) (Professional, error) {
	row := r.db.QueryRow(ctx,
		`SELECT `+professionalColumns+` FROM auth.professional WHERE registration = $1`, registration)
	p, err := scanProfessional(row)
	if errors.Is(err, pgx.ErrNoRows) {
		return Professional{}, ErrNotFound
	}
	if err != nil {
		return Professional{}, fmt.Errorf("find professional: %w", err)
	}
	return p, nil
}

// ListActive devolve os profissionais ativos ordenados por nome.
func (r *Postgres) ListActive(ctx context.Context) ([]Professional, error) {
	rows, err := r.db.Query(ctx,
		`SELECT `+professionalColumns+` FROM auth.professional WHERE active ORDER BY name, registration`)
	if err != nil {
		return nil, fmt.Errorf("list professionals: %w", err)
	}
	list, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (Professional, error) {
		return scanProfessional(row)
	})
	if err != nil {
		return nil, fmt.Errorf("list professionals: %w", err)
	}
	return list, nil
}

func scanProfessional(row pgx.Row) (Professional, error) {
	var p Professional
	err := row.Scan(&p.ID, &p.Registration, &p.RegistrationType, &p.Name, &p.Email, &p.Role, &p.PasswordHash, &p.Active)
	return p, err
}
