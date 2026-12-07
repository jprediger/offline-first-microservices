//go:build integration

// Testes de integração contra o Postgres do compose, usando o seed (db/init/03_seed.sql).
// Rodar com: go test -tags integration ./internal/repository/... (DATABASE_URL obrigatória).
package repository

import (
	"context"
	"errors"
	"os"
	"sort"
	"strings"
	"testing"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
	"golang.org/x/crypto/bcrypt"
)

// Senha de desenvolvimento documentada no próprio seed.
const seedPassword = "medicalfield-dev"

func newPool(t *testing.T) *pgxpool.Pool {
	t.Helper()
	url := os.Getenv("DATABASE_URL")
	if url == "" {
		t.Fatal("DATABASE_URL não definida")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	pool, err := pgxpool.New(ctx, url)
	if err != nil {
		t.Fatalf("pgxpool.New: %v", err)
	}
	if err := pool.Ping(ctx); err != nil {
		t.Fatalf("ping: %v", err)
	}
	t.Cleanup(pool.Close)
	return pool
}

// withTx roda o teste numa transação desfeita no final: o seed fica intacto.
func withTx(t *testing.T, pool *pgxpool.Pool) pgx.Tx {
	t.Helper()
	tx, err := pool.Begin(context.Background())
	if err != nil {
		t.Fatalf("begin: %v", err)
	}
	t.Cleanup(func() { _ = tx.Rollback(context.Background()) })
	return tx
}

func TestFindByRegistrationSeed(t *testing.T) {
	repo := NewPostgres(newPool(t))

	p, err := repo.FindByRegistration(context.Background(), "CRM12345")
	if err != nil {
		t.Fatalf("FindByRegistration: %v", err)
	}
	if p.ID == "" || p.RegistrationType != "crm" || p.Role != "physician" || !p.Active || p.Email == nil {
		t.Fatalf("profissional inesperado: %+v", p)
	}
	if !strings.HasPrefix(p.PasswordHash, "$2a$") {
		t.Fatalf("hash sem prefixo $2a$: %q", p.PasswordHash[:4])
	}
	// O hash do pgcrypto tem que ser aceito pelo bcrypt do Go.
	if err := bcrypt.CompareHashAndPassword([]byte(p.PasswordHash), []byte(seedPassword)); err != nil {
		t.Fatalf("bcrypt do Go não aceitou o hash do pgcrypto: %v", err)
	}
}

func TestFindByRegistrationNotFound(t *testing.T) {
	repo := NewPostgres(newPool(t))
	if _, err := repo.FindByRegistration(context.Background(), "NOPE0000"); !errors.Is(err, ErrNotFound) {
		t.Fatalf("esperava ErrNotFound, veio %v", err)
	}
}

func TestListActiveOrderedAndFiltered(t *testing.T) {
	tx := withTx(t, newPool(t))
	ctx := context.Background()
	if _, err := tx.Exec(ctx, `INSERT INTO auth.professional (registration, registration_type, name, role, password_hash, active)
		VALUES ('TESTINACTIVE', 'staff', 'AAA Inativo', 'admin', 'x', false)`); err != nil {
		t.Fatalf("insert: %v", err)
	}
	repo := NewPostgres(tx)

	list, err := repo.ListActive(ctx)
	if err != nil {
		t.Fatalf("ListActive: %v", err)
	}
	if len(list) < 4 {
		t.Fatalf("esperava os 4 do seed, veio %d", len(list))
	}
	names := make([]string, 0, len(list))
	for _, p := range list {
		if !p.Active || p.Registration == "TESTINACTIVE" {
			t.Fatalf("inativo na lista: %+v", p)
		}
		names = append(names, p.Name)
	}
	if !sort.StringsAreSorted(names) {
		t.Fatalf("lista fora de ordem por nome: %v", names)
	}

	// O inativo continua encontrável pelo registro, com active = false (o handler decide).
	p, err := repo.FindByRegistration(ctx, "TESTINACTIVE")
	if err != nil || p.Active {
		t.Fatalf("inativo: %+v, err %v", p, err)
	}
}
