package handler

import (
	"encoding/json"
	"net/http"
)

// Health responde 200 enquanto o processo estiver de pé.
func Health(w http.ResponseWriter, _ *http.Request) {
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(map[string]string{"status": "ok", "service": "auth"})
}
