package audit

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"sync"
	"time"

	"github.com/jackc/pgx/v5/pgconn"
)

// WriterSink grava cada entrada como uma linha JSON (stdout, para docker compose logs -f).
type WriterSink struct {
	mu sync.Mutex
	w  io.Writer
}

// NewWriterSink cria um WriterSink sobre w.
func NewWriterSink(w io.Writer) *WriterSink { return &WriterSink{w: w} }

// Write implementa Sink.
func (s *WriterSink) Write(_ context.Context, e Entry) {
	line, err := json.Marshal(e)
	if err != nil {
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	_, _ = s.w.Write(append(line, '\n'))
}

// Execer é o mínimo do pgx que o PostgresSink usa (*pgxpool.Pool satisfaz).
type Execer interface {
	Exec(ctx context.Context, sql string, args ...any) (pgconn.CommandTag, error)
}

// ErrBufferFull indica que uma entrada foi descartada porque a fila estava cheia.
var ErrBufferFull = errors.New("access log buffer full: entry dropped")

// insertTimeout limita cada INSERT: um banco lento não segura a fila para sempre.
const insertTimeout = 3 * time.Second

const insertSQL = `INSERT INTO audit.access_log
	("timestamp", service, source, ip, professional_id, method, route, status, duration_ms, request_id)
	VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)`

// PostgresSink grava em audit.access_log de forma assíncrona: Write só enfileira,
// e um worker faz os INSERTs. Fila cheia ou erro no banco viram chamadas a onError,
// nunca erro na requisição (a cópia no stdout continua valendo).
type PostgresSink struct {
	db      Execer
	onError func(error)

	mu     sync.RWMutex // protege closed contra Write concorrente com Close
	closed bool
	queue  chan Entry
	done   chan struct{}
}

// NewPostgresSink inicia o worker. buffer é o tamanho da fila; onError pode ser nil.
func NewPostgresSink(db Execer, buffer int, onError func(error)) *PostgresSink {
	if onError == nil {
		onError = func(error) {}
	}
	s := &PostgresSink{db: db, onError: onError, queue: make(chan Entry, buffer), done: make(chan struct{})}
	go s.run()
	return s
}

// Write implementa Sink. Não bloqueia: com a fila cheia, descarta.
func (s *PostgresSink) Write(_ context.Context, e Entry) {
	s.mu.RLock()
	defer s.mu.RUnlock()
	if s.closed {
		return
	}
	select {
	case s.queue <- e:
	default:
		s.onError(ErrBufferFull)
	}
}

// Close para de aceitar entradas e espera a fila esvaziar, ou o ctx acabar.
func (s *PostgresSink) Close(ctx context.Context) error {
	s.mu.Lock()
	if !s.closed {
		s.closed = true
		close(s.queue)
	}
	s.mu.Unlock()

	select {
	case <-s.done:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (s *PostgresSink) run() {
	defer close(s.done)
	for e := range s.queue {
		s.insert(e)
	}
}

func (s *PostgresSink) insert(e Entry) {
	ctx, cancel := context.WithTimeout(context.Background(), insertTimeout)
	defer cancel()
	_, err := s.db.Exec(ctx, insertSQL,
		e.Timestamp.UTC().Truncate(time.Millisecond), e.Service, e.Source, nullableArg(e.IP), nullableArg(e.ProfessionalID),
		e.Method, e.Route, e.Status, e.DurationMS, nullableArg(e.RequestID))
	if err != nil {
		s.onError(fmt.Errorf("insert access log: %w", err))
	}
}

// nullableArg converte "" em NULL para o pgx.
func nullableArg(v string) any {
	if v == "" {
		return nil
	}
	return v
}
