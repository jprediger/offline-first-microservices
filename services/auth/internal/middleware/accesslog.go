package middleware

import (
	"context"
	"net"
	"net/http"
	"strings"
	"time"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/audit"
)

// AccessLog é o elo de auditoria. Fica antes do RequireJWT para os 401 também
// serem registrados: cria o AuthInfo, deixa a requisição seguir e, na volta, lê
// o profissional preenchido pelo JWT e grava a entrada no sink.
func AccessLog(service string, sink audit.Sink, next http.Handler) http.Handler {
	return accessLog(service, sink, time.Now, next)
}

func accessLog(service string, sink audit.Sink, now func() time.Time, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := now()
		ctx, info := WithAuthInfo(r.Context())
		rec := &statusRecorder{ResponseWriter: w}

		// Roda na volta, depois que o resto da cadeia respondeu.
		defer func() {
			// Panic na rota antes de responder: o net/http devolve 500. Se o status
			// já foi enviado, vale o que o cliente recebeu.
			p := recover()
			status := rec.statusOr(http.StatusOK)
			if p != nil && rec.status == 0 {
				status = http.StatusInternalServerError
			}
			sink.Write(context.WithoutCancel(ctx), audit.Entry{
				Timestamp:      start,
				Service:        service,
				Source:         audit.SourceServer,
				IP:             clientIP(r),
				ProfessionalID: info.ProfessionalID(),
				Method:         r.Method,
				Route:          r.URL.Path,
				Status:         status,
				DurationMS:     now().Sub(start).Milliseconds(),
				RequestID:      RequestIDFrom(ctx),
			})
			if p != nil {
				panic(p)
			}
		}()

		next.ServeHTTP(rec, r.WithContext(ctx)) // passa adiante
	})
}

// statusRecorder guarda o status enviado ao cliente.
type statusRecorder struct {
	http.ResponseWriter
	status int
}

func (s *statusRecorder) WriteHeader(code int) {
	if s.status == 0 {
		s.status = code
	}
	s.ResponseWriter.WriteHeader(code)
}

func (s *statusRecorder) Write(b []byte) (int, error) {
	if s.status == 0 {
		s.status = http.StatusOK
	}
	return s.ResponseWriter.Write(b)
}

// Unwrap expõe o ResponseWriter original para o http.ResponseController.
func (s *statusRecorder) Unwrap() http.ResponseWriter { return s.ResponseWriter }

func (s *statusRecorder) statusOr(def int) int {
	if s.status == 0 {
		return def
	}
	return s.status
}

// clientIP devolve o IP de quem chamou. Atrás do gateway, RemoteAddr é o Nginx:
// vale o X-Real-IP que ele define, depois o primeiro do X-Forwarded-For.
// Confiar nesses headers é seguro porque só o gateway alcança os serviços.
func clientIP(r *http.Request) string {
	if ip := strings.TrimSpace(r.Header.Get("X-Real-IP")); ip != "" {
		return ip
	}
	if fwd := r.Header.Get("X-Forwarded-For"); fwd != "" {
		first, _, _ := strings.Cut(fwd, ",")
		if ip := strings.TrimSpace(first); ip != "" {
			return ip
		}
	}
	if host, _, err := net.SplitHostPort(r.RemoteAddr); err == nil {
		return host
	}
	return r.RemoteAddr
}
