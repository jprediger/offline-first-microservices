package config

import (
	"strings"
	"testing"
	"time"
)

const goodSecret = "0123456789abcdef0123456789abcdef" // 32 bytes

func envFrom(m map[string]string) func(string) string {
	return func(k string) string { return m[k] }
}

func TestLoadDefaults(t *testing.T) {
	cfg, err := Load(envFrom(map[string]string{
		"DATABASE_URL": "postgres://u:p@db:5432/x",
		"JWT_SECRET":   goodSecret,
	}))
	if err != nil {
		t.Fatalf("Load: %v", err)
	}
	if cfg.Port != "8080" {
		t.Errorf("Port = %q, quer 8080", cfg.Port)
	}
	if cfg.JWTTTL != 12*time.Hour {
		t.Errorf("JWTTTL = %v, quer 12h", cfg.JWTTTL)
	}
	if string(cfg.JWTSecret) != goodSecret || cfg.DatabaseURL != "postgres://u:p@db:5432/x" {
		t.Errorf("config inesperada: %+v", cfg)
	}
}

func TestLoadCustomValues(t *testing.T) {
	cfg, err := Load(envFrom(map[string]string{
		"PORT":          "9000",
		"DATABASE_URL":  "postgres://x",
		"JWT_SECRET":    goodSecret,
		"JWT_TTL_HOURS": "8",
	}))
	if err != nil {
		t.Fatalf("Load: %v", err)
	}
	if cfg.Port != "9000" || cfg.JWTTTL != 8*time.Hour {
		t.Errorf("config inesperada: %+v", cfg)
	}
}

func TestLoadErrors(t *testing.T) {
	cases := []struct {
		name    string
		env     map[string]string
		wantErr string
	}{
		{"sem JWT_SECRET", map[string]string{"DATABASE_URL": "postgres://x"}, "JWT_SECRET"},
		{"JWT_SECRET curto", map[string]string{"DATABASE_URL": "postgres://x", "JWT_SECRET": strings.Repeat("a", 31)}, "JWT_SECRET"},
		{"sem DATABASE_URL", map[string]string{"JWT_SECRET": goodSecret}, "DATABASE_URL"},
		{"TTL não numérico", map[string]string{"DATABASE_URL": "postgres://x", "JWT_SECRET": goodSecret, "JWT_TTL_HOURS": "doze"}, "JWT_TTL_HOURS"},
		{"TTL zero", map[string]string{"DATABASE_URL": "postgres://x", "JWT_SECRET": goodSecret, "JWT_TTL_HOURS": "0"}, "JWT_TTL_HOURS"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			_, err := Load(envFrom(tc.env))
			if err == nil || !strings.Contains(err.Error(), tc.wantErr) {
				t.Fatalf("erro = %v, quer mencionar %s", err, tc.wantErr)
			}
		})
	}
}
