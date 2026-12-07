package audit

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgconn"
)

func sampleEntry() Entry {
	return Entry{
		Timestamp:      time.Date(2026, 11, 29, 17, 0, 0, 123_456_789, time.FixedZone("BRT", -3*3600)),
		Service:        "auth",
		Source:         SourceServer,
		IP:             "10.0.0.15",
		ProfessionalID: "CRM12345",
		Method:         "GET",
		Route:          "/profissional",
		Status:         200,
		DurationMS:     42,
		RequestID:      "6f1c2c1e-0000-4000-8000-000000000000",
	}
}

// O JSON tem exatamente os campos do contrato (docs/log-contract.md), nessa grafia.
func TestEntryJSONFollowsContract(t *testing.T) {
	raw, err := json.Marshal(sampleEntry())
	if err != nil {
		t.Fatalf("Marshal: %v", err)
	}
	var got map[string]any
	if err := json.Unmarshal(raw, &got); err != nil {
		t.Fatalf("Unmarshal: %v", err)
	}
	want := map[string]any{
		"timestamp":       "2026-11-29T20:00:00.123Z", // UTC, milissegundos
		"service":         "auth",
		"source":          "server",
		"ip":              "10.0.0.15",
		"professional_id": "CRM12345",
		"method":          "GET",
		"route":           "/profissional",
		"status":          float64(200),
		"duration_ms":     float64(42),
		"request_id":      "6f1c2c1e-0000-4000-8000-000000000000",
	}
	if len(got) != len(want) {
		t.Fatalf("campos = %v, quer %v", got, want)
	}
	for k, v := range want {
		if got[k] != v {
			t.Errorf("%s = %#v, quer %#v", k, got[k], v)
		}
	}
}

// Requisição não autenticada: professional_id sai como null, não "".
func TestEntryJSONNullProfessional(t *testing.T) {
	e := sampleEntry()
	e.ProfessionalID = ""
	raw, _ := json.Marshal(e)
	if !strings.Contains(string(raw), `"professional_id":null`) {
		t.Fatalf("professional_id deveria ser null: %s", raw)
	}
}

func TestWriterSinkWritesOneJSONLinePerEntry(t *testing.T) {
	var buf bytes.Buffer
	sink := NewWriterSink(&buf)
	sink.Write(context.Background(), sampleEntry())
	sink.Write(context.Background(), sampleEntry())

	lines := strings.Split(strings.TrimRight(buf.String(), "\n"), "\n")
	if len(lines) != 2 {
		t.Fatalf("linhas = %d, quer 2: %q", len(lines), buf.String())
	}
	for _, l := range lines {
		if !json.Valid([]byte(l)) {
			t.Fatalf("linha não é JSON: %q", l)
		}
	}
}

type recordingSink struct {
	mu      sync.Mutex
	entries []Entry
}

func (r *recordingSink) Write(_ context.Context, e Entry) {
	r.mu.Lock()
	defer r.mu.Unlock()
	r.entries = append(r.entries, e)
}

func TestMultiWritesToAll(t *testing.T) {
	a, b := &recordingSink{}, &recordingSink{}
	Multi{a, b}.Write(context.Background(), sampleEntry())
	if len(a.entries) != 1 || len(b.entries) != 1 {
		t.Fatalf("a=%d b=%d, quer 1 e 1", len(a.entries), len(b.entries))
	}
}

// fakeExec simula o pgx: grava os argumentos e pode falhar ou travar.
type fakeExec struct {
	mu    sync.Mutex
	calls [][]any
	err   error
	block chan struct{} // se não for nil, Exec espera até ser fechado
}

func (f *fakeExec) Exec(_ context.Context, _ string, args ...any) (pgconn.CommandTag, error) {
	if f.block != nil {
		<-f.block
	}
	f.mu.Lock()
	defer f.mu.Unlock()
	f.calls = append(f.calls, args)
	return pgconn.CommandTag{}, f.err
}

func (f *fakeExec) count() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return len(f.calls)
}

func TestPostgresSinkInsertsContractFields(t *testing.T) {
	db := &fakeExec{}
	sink := NewPostgresSink(db, 8, nil)
	sink.Write(context.Background(), sampleEntry())
	if err := sink.Close(context.Background()); err != nil {
		t.Fatalf("Close: %v", err)
	}

	if db.count() != 1 {
		t.Fatalf("inserts = %d, quer 1", db.count())
	}
	args := db.calls[0]
	e := sampleEntry()
	want := []any{e.Timestamp.UTC().Truncate(time.Millisecond), "auth", "server", "10.0.0.15", "CRM12345", "GET", "/profissional", 200, int64(42), e.RequestID}
	if len(args) != len(want) {
		t.Fatalf("args = %v", args)
	}
	for i := range want {
		if ts, ok := want[i].(time.Time); ok {
			if got, ok := args[i].(time.Time); !ok || !got.Equal(ts) {
				t.Errorf("arg %d = %v, quer %v", i, args[i], ts)
			}
			continue
		}
		if args[i] != want[i] {
			t.Errorf("arg %d = %#v, quer %#v", i, args[i], want[i])
		}
	}
}

func TestPostgresSinkNullProfessionalAndEmptyIP(t *testing.T) {
	db := &fakeExec{}
	sink := NewPostgresSink(db, 8, nil)
	e := sampleEntry()
	e.ProfessionalID, e.IP = "", ""
	sink.Write(context.Background(), e)
	_ = sink.Close(context.Background())

	if args := db.calls[0]; args[3] != nil || args[4] != nil {
		t.Fatalf("ip/professional_id vazios devem ir como NULL: %#v %#v", args[3], args[4])
	}
}

// Falha no banco não pode derrubar nada: só vai para o onError.
func TestPostgresSinkReportsInsertErrors(t *testing.T) {
	db := &fakeExec{err: errors.New("db down")}
	var mu sync.Mutex
	var reported []error
	sink := NewPostgresSink(db, 8, func(err error) { mu.Lock(); reported = append(reported, err); mu.Unlock() })
	sink.Write(context.Background(), sampleEntry())
	_ = sink.Close(context.Background())

	mu.Lock()
	defer mu.Unlock()
	if len(reported) != 1 {
		t.Fatalf("erros reportados = %d, quer 1", len(reported))
	}
}

// Buffer cheio descarta (best-effort): Write nunca bloqueia a requisição.
func TestPostgresSinkDropsWhenBufferFull(t *testing.T) {
	db := &fakeExec{block: make(chan struct{})}
	var mu sync.Mutex
	dropped := 0
	sink := NewPostgresSink(db, 1, func(err error) {
		if errors.Is(err, ErrBufferFull) {
			mu.Lock()
			dropped++
			mu.Unlock()
		}
	})

	done := make(chan struct{})
	go func() {
		for range 5 {
			sink.Write(context.Background(), sampleEntry())
		}
		close(done)
	}()
	select {
	case <-done:
	case <-time.After(2 * time.Second):
		t.Fatal("Write bloqueou com o buffer cheio")
	}

	close(db.block)
	_ = sink.Close(context.Background())
	mu.Lock()
	defer mu.Unlock()
	if dropped == 0 {
		t.Fatal("esperava descartes com o buffer cheio")
	}
	if db.count()+dropped != 5 {
		t.Fatalf("gravados %d + descartados %d != 5", db.count(), dropped)
	}
}

func TestPostgresSinkWriteAfterCloseIsSafe(t *testing.T) {
	sink := NewPostgresSink(&fakeExec{}, 1, nil)
	_ = sink.Close(context.Background())
	sink.Write(context.Background(), sampleEntry()) // não pode dar panic
	if err := sink.Close(context.Background()); err != nil {
		t.Fatalf("segundo Close: %v", err)
	}
}

func TestPostgresSinkCloseRespectsContext(t *testing.T) {
	db := &fakeExec{block: make(chan struct{})}
	defer close(db.block)
	sink := NewPostgresSink(db, 4, nil)
	sink.Write(context.Background(), sampleEntry())

	ctx, cancel := context.WithTimeout(context.Background(), 50*time.Millisecond)
	defer cancel()
	if err := sink.Close(ctx); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("Close = %v, quer DeadlineExceeded", err)
	}
}
