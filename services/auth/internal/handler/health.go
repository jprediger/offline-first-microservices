package handler

import (
	"net/http"

	"github.com/medicalfield/offline-first-microservices/services/auth/internal/httpjson"
)

// Health responde 200 enquanto o processo estiver de pé.
func Health(w http.ResponseWriter, _ *http.Request) {
	httpjson.Write(w, http.StatusOK, map[string]string{"status": "ok", "service": "auth"})
}
