// Package config: leitura e validação das variáveis de ambiente do auth.
package config

import (
	"errors"
	"fmt"
	"strconv"
	"time"
)

// MinSecretBytes é o tamanho mínimo aceito para o JWT_SECRET (256 bits para HS256).
const MinSecretBytes = 32

// Config do serviço auth.
type Config struct {
	Port        string
	DatabaseURL string
	JWTSecret   []byte
	JWTTTL      time.Duration
}

// Load monta a Config a partir de getenv (os.Getenv em produção) e falha
// se algo obrigatório faltar ou for inseguro: o serviço não deve subir assim.
func Load(getenv func(string) string) (Config, error) {
	cfg := Config{
		Port:        getenv("PORT"),
		DatabaseURL: getenv("DATABASE_URL"),
		JWTSecret:   []byte(getenv("JWT_SECRET")),
		JWTTTL:      12 * time.Hour,
	}
	if cfg.Port == "" {
		cfg.Port = "8080"
	}

	var errs []error
	if cfg.DatabaseURL == "" {
		errs = append(errs, errors.New("DATABASE_URL is required"))
	}
	if len(cfg.JWTSecret) < MinSecretBytes {
		errs = append(errs, fmt.Errorf("JWT_SECRET must have at least %d bytes", MinSecretBytes))
	}
	if raw := getenv("JWT_TTL_HOURS"); raw != "" {
		hours, err := strconv.Atoi(raw)
		if err != nil || hours <= 0 {
			errs = append(errs, fmt.Errorf("JWT_TTL_HOURS must be a positive integer, got %q", raw))
		} else {
			cfg.JWTTTL = time.Duration(hours) * time.Hour
		}
	}
	if len(errs) > 0 {
		return Config{}, errors.Join(errs...)
	}
	return cfg, nil
}
