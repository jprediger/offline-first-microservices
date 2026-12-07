package handler

import (
	"context"
	"time"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/repository"
	"github.com/medicalfield/offline-first-microservices/services/auth/internal/token"
)

// ProfessionalStore é o que os handlers precisam do repositório.
// Interface pequena e do lado de quem consome: nos testes entra um fake.
type ProfessionalStore interface {
	FindByRegistration(ctx context.Context, registration string) (repository.Professional, error)
	ListActive(ctx context.Context) ([]repository.Professional, error)
}

// TokenIssuer é o que o login precisa do pacote token.
type TokenIssuer interface {
	Issue(s token.Subject) (string, time.Time, error)
	TTL() time.Duration
}
