//go:build integration

// Rodar com: go test -tags integration ./internal/audit/... (DATABASE_URL obrigatória).
package audit

import (
	"context"
	"os"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"
)

// O INSERT real em audit.access_log, com o contrato e o NULL do professional_id.
func TestPostgresSinkWritesToAccessLog(t *testing.T) {
	url := os.Getenv("DATABASE_URL")
	if url == "" {
		t.Fatal("DATABASE_URL não definida")
	}
	ctx := context.Background()
	pool, err := pgxpool.New(ctx, url)
	if err != nil {
		t.Fatalf("pgxpool.New: %v", err)
	}
	defer pool.Close()

	// audit.access_log é só inserção: o teste usa um request_id único e não apaga nada.
	reqID := "it-auth-" + time.Now().UTC().Format("20060102T150405.000000000")
	e := sampleEntry()
	e.ProfessionalID = ""
	e.RequestID = reqID

	sink := NewPostgresSink(pool, 4, func(err error) { t.Errorf("onError: %v", err) })
	sink.Write(ctx, e)
	if err := sink.Close(ctx); err != nil {
		t.Fatalf("Close: %v", err)
	}

	var (
		ts                     time.Time
		service, source, route string
		professional           *string
		status, duration       int
	)
	err = pool.QueryRow(ctx, `SELECT "timestamp", service, source, professional_id, route, status, duration_ms
		FROM audit.access_log WHERE request_id = $1`, reqID).
		Scan(&ts, &service, &source, &professional, &route, &status, &duration)
	if err != nil {
		t.Fatalf("SELECT: %v", err)
	}
	if !ts.Equal(e.Timestamp.Truncate(time.Millisecond)) || service != "auth" || source != "server" || professional != nil ||
		route != "/profissional" || status != 200 || duration != 42 {
		t.Fatalf("linha inesperada: %v %s %s %v %s %d %d", ts, service, source, professional, route, status, duration)
	}
}
