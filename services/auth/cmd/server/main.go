// Serviço auth: autenticação de profissionais e emissão de JWT.
package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/apidocs"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/audit"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/config"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/handler"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/middleware"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/repository"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

// serviceName é o valor do campo "service" no log de acesso.
const serviceName = "auth"

// accessLogBuffer é a fila de INSERTs em audit.access_log (descarta se encher).
const accessLogBuffer = 1024

func main() {
	logger := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	slog.SetDefault(logger)

	// Sem JWT_SECRET forte ou sem DATABASE_URL o serviço não sobe.
	cfg, err := config.Load(os.Getenv)
	if err != nil {
		logger.Error("configuração inválida", "err", err)
		os.Exit(1)
	}

	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	pool, err := pgxpool.New(ctx, cfg.DatabaseURL)
	if err == nil {
		err = pool.Ping(ctx)
	}
	cancel()
	if err != nil {
		logger.Error("falha ao conectar no banco", "err", err)
		os.Exit(1)
	}
	defer pool.Close()

	// Log de acesso: stdout (ao vivo) + audit.access_log (best-effort, assíncrono).
	dbSink := audit.NewPostgresSink(pool, accessLogBuffer, func(err error) {
		logger.Warn("access log não gravado no banco", "err", err)
	})
	sink := audit.Multi{audit.NewWriterSink(os.Stdout), dbSink}

	srv := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           routes(repository.NewPostgres(pool), token.NewManager(cfg.JWTSecret, cfg.JWTTTL), sink),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       10 * time.Second,
		WriteTimeout:      15 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	go func() {
		logger.Info("auth iniciado", "addr", srv.Addr)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			logger.Error("falha no servidor", "err", err)
			os.Exit(1)
		}
	}()

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)
	<-stop

	shutdownCtx, cancelShutdown := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancelShutdown()
	_ = srv.Shutdown(shutdownCtx)
	// Depois do Shutdown nenhuma requisição nova entra: esvazia a fila antes de fechar o pool.
	if err := dbSink.Close(shutdownCtx); err != nil {
		logger.Warn("fila do access log não esvaziou no shutdown", "err", err)
	}
}

// routes monta a Chain of Responsibility do auth: RequestID → AccessLog → JWT → rota.
//
// RequestID e AccessLog são globais (valem para /health, o login e até os 404/405),
// e o AccessLog fica antes do JWT para os 401 também irem para a auditoria.
// O elo JWT fica por rota: /health e POST /auth/login ficam de fora sem lista de exceções.
func routes(store handler.ProfessionalStore, tokens *token.Manager, sink audit.Sink) http.Handler {
	mux := http.NewServeMux()
	for _, r := range apiRoutes(store, tokens) {
		mux.Handle(r.pattern, r.handler)
	}
	// O próprio OpenAPI fica fora de apiRoutes: não é uma rota documentada nele.
	mux.HandleFunc("GET /openapi.json", apidocs.Handler)

	// Chain of Responsibility: cada linha embrulha a anterior, então a requisição
	// entra pela última e percorre RequestID → AccessLog → mux → (JWT na rota) → rota.
	var h http.Handler = mux
	h = middleware.AccessLog(serviceName, sink, h)
	h = middleware.RequestID(h)
	return h
}

type route struct {
	pattern string // "MÉTODO /caminho", no formato do http.ServeMux
	handler http.Handler
}

// apiRoutes são as rotas da API. Cada uma precisa estar em internal/apidocs/openapi.json
// (TestOpenAPIMatchesRoutes confere nos dois sentidos).
func apiRoutes(store handler.ProfessionalStore, tokens *token.Manager) []route {
	return []route{
		{"GET /health", http.HandlerFunc(handler.Health)},
		{"POST /auth/login", handler.NewLogin(store, tokens)},
		{"GET /profissional", middleware.RequireJWT(tokens, handler.NewProfessionals(store))},
	}
}
