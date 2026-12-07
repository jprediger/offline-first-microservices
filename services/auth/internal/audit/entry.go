// Package audit: registro de acesso no formato do contrato de log (docs/log-contract.md)
// e os destinos onde ele é gravado (stdout e audit.access_log).
package audit

import (
	"context"
	"encoding/json"
	"time"
)

// Valores do campo "source".
const (
	SourceServer = "server" // gerado pelo middleware do serviço
	SourceClient = "client" // enviado pelo client offline via POST /log (E7)
)

// TimestampLayout é o formato do "timestamp" no JSON: ISO 8601 em UTC, com milissegundos.
const TimestampLayout = "2006-01-02T15:04:05.000Z07:00"

// Entry é uma linha do log de acesso. Campos vazios (IP, ProfessionalID) saem como null.
// Nunca leva corpo da requisição nem dado de paciente (LGPD).
type Entry struct {
	Timestamp      time.Time // início da requisição
	Service        string
	Source         string
	IP             string
	ProfessionalID string // "" = requisição não autenticada
	Method         string
	Route          string // caminho sem a query string
	Status         int
	DurationMS     int64
	RequestID      string
}

// MarshalJSON escreve exatamente os campos do contrato.
func (e Entry) MarshalJSON() ([]byte, error) {
	return json.Marshal(struct {
		Timestamp      string  `json:"timestamp"`
		Service        string  `json:"service"`
		Source         string  `json:"source"`
		IP             *string `json:"ip"`
		ProfessionalID *string `json:"professional_id"`
		Method         string  `json:"method"`
		Route          string  `json:"route"`
		Status         int     `json:"status"`
		DurationMS     int64   `json:"duration_ms"`
		RequestID      *string `json:"request_id"`
	}{
		Timestamp:      e.Timestamp.UTC().Format(TimestampLayout),
		Service:        e.Service,
		Source:         e.Source,
		IP:             nullable(e.IP),
		ProfessionalID: nullable(e.ProfessionalID),
		Method:         e.Method,
		Route:          e.Route,
		Status:         e.Status,
		DurationMS:     e.DurationMS,
		RequestID:      nullable(e.RequestID),
	})
}

func nullable(s string) *string {
	if s == "" {
		return nil
	}
	return &s
}

// Sink é um destino do log de acesso. Write é best-effort: nunca falha a
// requisição e não deve bloquear por muito tempo.
type Sink interface {
	Write(ctx context.Context, e Entry)
}

// Multi grava a mesma entrada em vários destinos, na ordem.
type Multi []Sink

// Write implementa Sink.
func (m Multi) Write(ctx context.Context, e Entry) {
	for _, s := range m {
		s.Write(ctx, e)
	}
}
