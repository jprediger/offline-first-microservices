package middleware

import (
	"context"
	"net/http"
	"net/http/httptest"
	"regexp"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/audit"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

type memorySink struct {
	mu      sync.Mutex
	entries []audit.Entry
}

func (m *memorySink) Write(_ context.Context, e audit.Entry) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.entries = append(m.entries, e)
}

func (m *memorySink) only(t *testing.T) audit.Entry {
	t.Helper()
	m.mu.Lock()
	defer m.mu.Unlock()
	if len(m.entries) != 1 {
		t.Fatalf("entradas = %d, quer 1", len(m.entries))
	}
	return m.entries[0]
}

var uuidV4 = regexp.MustCompile(`^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$`)

func TestRequestIDGeneratesWhenMissing(t *testing.T) {
	var seen string
	h := RequestID(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		seen = RequestIDFrom(r.Context())
	}))
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/", nil))

	if !uuidV4.MatchString(seen) {
		t.Fatalf("request_id gerado = %q, quer UUID v4", seen)
	}
	if rec.Header().Get(RequestIDHeader) != seen {
		t.Fatalf("header de resposta = %q, quer %q", rec.Header().Get(RequestIDHeader), seen)
	}
}

func TestRequestIDReusesIncomingHeader(t *testing.T) {
	cases := []struct {
		name, in string
		reuse    bool
	}{
		{"uuid do gateway", "6f1c2c1e-0000-4000-8000-000000000000", true},
		{"hex do nginx", "0123456789abcdef0123456789abcdef", true},
		{"com espaço", "abc def", false},
		{"injeção de linha", "abc\ndef", false},
		{"longo demais", strings.Repeat("a", 129), false},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			var seen string
			h := RequestID(http.HandlerFunc(func(_ http.ResponseWriter, r *http.Request) { seen = RequestIDFrom(r.Context()) }))
			req := httptest.NewRequest(http.MethodGet, "/", nil)
			req.Header.Set(RequestIDHeader, tc.in)
			h.ServeHTTP(httptest.NewRecorder(), req)

			if tc.reuse && seen != tc.in {
				t.Fatalf("request_id = %q, quer reaproveitar %q", seen, tc.in)
			}
			if !tc.reuse && !uuidV4.MatchString(seen) {
				t.Fatalf("request_id = %q, quer um novo UUID", seen)
			}
		})
	}
}

func TestAccessLogRecordsRequest(t *testing.T) {
	sink := &memorySink{}
	start := time.Date(2026, 12, 7, 12, 0, 0, 0, time.UTC)
	clock := []time.Time{start, start.Add(42 * time.Millisecond)}
	now := func() time.Time { t := clock[0]; clock = clock[1:]; return t }
	route := http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
	})

	h := RequestID(accessLog("auth", sink, now, route))

	req := httptest.NewRequest(http.MethodPost, "/auth/login?debug=1", nil)
	req.Header.Set(RequestIDHeader, "req-1")
	req.Header.Set("X-Real-IP", "10.0.0.15")
	h.ServeHTTP(httptest.NewRecorder(), req)

	e := sink.only(t)
	if !e.Timestamp.Equal(start) || e.DurationMS != 42 {
		t.Errorf("timestamp/duração = %v/%d", e.Timestamp, e.DurationMS)
	}
	if e.Service != "auth" || e.Source != audit.SourceServer {
		t.Errorf("service/source = %q/%q", e.Service, e.Source)
	}
	if e.Method != "POST" || e.Route != "/auth/login" || e.Status != http.StatusCreated {
		t.Errorf("method/route/status = %s %s %d (a query string não entra no log)", e.Method, e.Route, e.Status)
	}
	if e.IP != "10.0.0.15" || e.RequestID != "req-1" || e.ProfessionalID != "" {
		t.Errorf("ip/request_id/professional = %q/%q/%q", e.IP, e.RequestID, e.ProfessionalID)
	}
}

func TestAccessLogDefaultsTo200WhenHandlerOnlyWrites(t *testing.T) {
	sink := &memorySink{}
	h := AccessLog("auth", sink, http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte("ok"))
	}))
	h.ServeHTTP(httptest.NewRecorder(), httptest.NewRequest(http.MethodGet, "/health", nil))
	if s := sink.only(t).Status; s != http.StatusOK {
		t.Fatalf("status = %d, quer 200", s)
	}
}

// Com a cadeia na ordem do contrato, o 401 do JWT também vai para a auditoria,
// e a requisição autenticada leva o professional_id.
func TestAccessLogBeforeJWTRecords401AndProfessional(t *testing.T) {
	tokens := token.NewManager(secret, time.Hour)
	valid, _, _ := tokens.Issue(token.Subject{Registration: "CRM12345", Role: "physician"})
	ok := http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusOK) })

	for _, tc := range []struct {
		name, auth, wantProf string
		wantStatus           int
	}{
		{"sem token", "", "", http.StatusUnauthorized},
		{"com token", "Bearer " + valid, "CRM12345", http.StatusOK},
	} {
		t.Run(tc.name, func(t *testing.T) {
			sink := &memorySink{}
			h := RequestID(AccessLog("auth", sink, RequireJWT(tokens, ok)))
			req := httptest.NewRequest(http.MethodGet, "/profissional", nil)
			if tc.auth != "" {
				req.Header.Set("Authorization", tc.auth)
			}
			h.ServeHTTP(httptest.NewRecorder(), req)

			e := sink.only(t)
			if e.Status != tc.wantStatus || e.ProfessionalID != tc.wantProf {
				t.Fatalf("status %d professional %q; quer %d %q", e.Status, e.ProfessionalID, tc.wantStatus, tc.wantProf)
			}
			if !uuidV4.MatchString(e.RequestID) {
				t.Fatalf("request_id = %q", e.RequestID)
			}
		})
	}
}

// Um panic na rota vira 500 no log e continua subindo para o net/http.
func TestAccessLogRecordsPanicAs500(t *testing.T) {
	sink := &memorySink{}
	h := AccessLog("auth", sink, http.HandlerFunc(func(http.ResponseWriter, *http.Request) { panic("boom") }))

	func() {
		defer func() {
			if recover() == nil {
				t.Fatal("o panic deveria continuar subindo")
			}
		}()
		h.ServeHTTP(httptest.NewRecorder(), httptest.NewRequest(http.MethodGet, "/x", nil))
	}()
	if s := sink.only(t).Status; s != http.StatusInternalServerError {
		t.Fatalf("status = %d, quer 500", s)
	}
}

func TestClientIP(t *testing.T) {
	cases := []struct {
		name, realIP, fwd, remote, want string
	}{
		{"X-Real-IP do gateway", "10.0.0.15", "1.1.1.1", "172.18.0.5:4000", "10.0.0.15"},
		{"primeiro do X-Forwarded-For", "", "203.0.113.9, 172.18.0.2", "172.18.0.5:4000", "203.0.113.9"},
		{"sem proxy", "", "", "192.168.1.10:5555", "192.168.1.10"},
		{"remote sem porta", "", "", "192.168.1.10", "192.168.1.10"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			req := httptest.NewRequest(http.MethodGet, "/", nil)
			req.RemoteAddr = tc.remote
			if tc.realIP != "" {
				req.Header.Set("X-Real-IP", tc.realIP)
			}
			if tc.fwd != "" {
				req.Header.Set("X-Forwarded-For", tc.fwd)
			}
			if got := clientIP(req); got != tc.want {
				t.Fatalf("clientIP = %q, quer %q", got, tc.want)
			}
		})
	}
}

// O wrapper de status não pode esconder o ResponseWriter original (Flush etc.).
func TestStatusRecorderUnwraps(t *testing.T) {
	rec := httptest.NewRecorder()
	sr := &statusRecorder{ResponseWriter: rec}
	if sr.Unwrap() != rec {
		t.Fatal("Unwrap deve devolver o ResponseWriter original")
	}
	if err := http.NewResponseController(sr).Flush(); err != nil {
		t.Fatalf("Flush via ResponseController: %v", err)
	}
}

// Panic depois da resposta enviada: o log fica com o status que o cliente recebeu.
func TestAccessLogKeepsSentStatusOnLatePanic(t *testing.T) {
	sink := &memorySink{}
	h := AccessLog("auth", sink, http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusOK)
		panic(http.ErrAbortHandler)
	}))
	func() {
		defer func() { _ = recover() }()
		h.ServeHTTP(httptest.NewRecorder(), httptest.NewRequest(http.MethodGet, "/x", nil))
	}()
	if s := sink.only(t).Status; s != http.StatusOK {
		t.Fatalf("status = %d, quer 200 (já enviado)", s)
	}
}
