package handler

import (
	"log/slog"
	"net/http"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/httpjson"
)

// professionalDTO é o profissional como sai na API: sem password_hash.
type professionalDTO struct {
	ID               string  `json:"id"`
	Registration     string  `json:"registration"`
	RegistrationType string  `json:"registration_type"`
	Name             string  `json:"name"`
	Email            *string `json:"email"`
	Role             string  `json:"role"`
	Active           bool    `json:"active"`
}

// Professionals atende GET /profissional (protegida pelo RequireJWT no main).
type Professionals struct {
	store ProfessionalStore
}

// NewProfessionals cria o handler da listagem de profissionais.
func NewProfessionals(store ProfessionalStore) *Professionals {
	return &Professionals{store: store}
}

func (h *Professionals) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	list, err := h.store.ListActive(r.Context())
	if err != nil {
		slog.ErrorContext(r.Context(), "profissional: falha ao listar", "err", err)
		httpjson.Error(w, http.StatusInternalServerError, "internal error")
		return
	}

	out := make([]professionalDTO, 0, len(list)) // lista vazia sai como [], não null
	for _, p := range list {
		out = append(out, professionalDTO{
			ID:               p.ID,
			Registration:     p.Registration,
			RegistrationType: p.RegistrationType,
			Name:             p.Name,
			Email:            p.Email,
			Role:             p.Role,
			Active:           p.Active,
		})
	}
	httpjson.Write(w, http.StatusOK, out)
}
