package token

import (
	"errors"
	"strings"
	"testing"
	"time"

	"github.com/golang-jwt/jwt/v5"
)

var testSecret = []byte("0123456789abcdef0123456789abcdef")

var testSubject = Subject{
	Registration:     "CRM12345",
	RegistrationType: "crm",
	Name:             "Dra. Helena Martins",
	Role:             "physician",
}

func TestIssueAndValidate(t *testing.T) {
	m := NewManager(testSecret, 12*time.Hour)

	raw, expiresAt, err := m.Issue(testSubject)
	if err != nil {
		t.Fatalf("Issue: %v", err)
	}
	if got := time.Until(expiresAt); got < 11*time.Hour || got > 12*time.Hour {
		t.Fatalf("expiresAt fora do TTL: %v", got)
	}

	claims, err := m.Validate(raw)
	if err != nil {
		t.Fatalf("Validate: %v", err)
	}
	if claims.Subject != "CRM12345" || claims.Role != "physician" || claims.Name != "Dra. Helena Martins" || claims.RegistrationType != "crm" {
		t.Fatalf("claims inesperados: %+v", claims)
	}
	if claims.Issuer != Issuer {
		t.Fatalf("issuer = %q, quer %q", claims.Issuer, Issuer)
	}
	if claims.IssuedAt == nil || claims.ExpiresAt == nil {
		t.Fatal("iat e exp devem estar presentes")
	}
	if !claims.ExpiresAt.Time.Equal(expiresAt.Truncate(time.Second)) {
		t.Fatalf("exp = %v, quer %v", claims.ExpiresAt.Time, expiresAt)
	}
}

func TestValidateRejectsExpired(t *testing.T) {
	m := NewManager(testSecret, time.Hour)
	// Emite como se fosse duas horas atrás: o token já venceu.
	m.now = func() time.Time { return time.Now().Add(-2 * time.Hour) }
	raw, _, err := m.Issue(testSubject)
	if err != nil {
		t.Fatalf("Issue: %v", err)
	}

	m.now = time.Now
	if _, err := m.Validate(raw); !errors.Is(err, ErrInvalidToken) {
		t.Fatalf("esperava ErrInvalidToken, veio %v", err)
	}
}

func TestValidateRejectsWrongSignature(t *testing.T) {
	other := NewManager([]byte("ffffffffffffffffffffffffffffffff"), time.Hour)
	raw, _, err := other.Issue(testSubject)
	if err != nil {
		t.Fatalf("Issue: %v", err)
	}

	if _, err := NewManager(testSecret, time.Hour).Validate(raw); !errors.Is(err, ErrInvalidToken) {
		t.Fatalf("esperava ErrInvalidToken, veio %v", err)
	}
}

func TestValidateRejectsAlgNone(t *testing.T) {
	claims := validClaims()
	raw, err := jwt.NewWithClaims(jwt.SigningMethodNone, claims).SignedString(jwt.UnsafeAllowNoneSignatureType)
	if err != nil {
		t.Fatalf("assinar com none: %v", err)
	}

	if _, err := NewManager(testSecret, time.Hour).Validate(raw); !errors.Is(err, ErrInvalidToken) {
		t.Fatalf("esperava ErrInvalidToken, veio %v", err)
	}
}

func TestValidateRejectsOtherHMACAlgorithm(t *testing.T) {
	// Mesma chave, mas HS512: só HS256 é aceito.
	raw, err := jwt.NewWithClaims(jwt.SigningMethodHS512, validClaims()).SignedString(testSecret)
	if err != nil {
		t.Fatalf("assinar com HS512: %v", err)
	}

	if _, err := NewManager(testSecret, time.Hour).Validate(raw); !errors.Is(err, ErrInvalidToken) {
		t.Fatalf("esperava ErrInvalidToken, veio %v", err)
	}
}

func TestValidateRejectsWrongIssuer(t *testing.T) {
	claims := validClaims()
	claims.Issuer = "someone-else"
	raw, err := jwt.NewWithClaims(jwt.SigningMethodHS256, claims).SignedString(testSecret)
	if err != nil {
		t.Fatalf("assinar: %v", err)
	}

	if _, err := NewManager(testSecret, time.Hour).Validate(raw); !errors.Is(err, ErrInvalidToken) {
		t.Fatalf("esperava ErrInvalidToken, veio %v", err)
	}
}

func TestValidateRejectsMissingExpiration(t *testing.T) {
	claims := validClaims()
	claims.ExpiresAt = nil
	raw, err := jwt.NewWithClaims(jwt.SigningMethodHS256, claims).SignedString(testSecret)
	if err != nil {
		t.Fatalf("assinar: %v", err)
	}

	if _, err := NewManager(testSecret, time.Hour).Validate(raw); !errors.Is(err, ErrInvalidToken) {
		t.Fatalf("esperava ErrInvalidToken, veio %v", err)
	}
}

func TestValidateRejectsGarbage(t *testing.T) {
	for _, raw := range []string{"", "abc", strings.Repeat("a.", 3)} {
		if _, err := NewManager(testSecret, time.Hour).Validate(raw); !errors.Is(err, ErrInvalidToken) {
			t.Fatalf("%q: esperava ErrInvalidToken, veio %v", raw, err)
		}
	}
}

func validClaims() *Claims {
	now := time.Now()
	return &Claims{
		Role:             "physician",
		Name:             "Dra. Helena Martins",
		RegistrationType: "crm",
		RegisteredClaims: jwt.RegisteredClaims{
			Subject:   "CRM12345",
			Issuer:    Issuer,
			IssuedAt:  jwt.NewNumericDate(now),
			ExpiresAt: jwt.NewNumericDate(now.Add(time.Hour)),
		},
	}
}
