// Package token: emissão e validação do JWT (HS256) do MedicalField.
//
// Os outros serviços (clinical, document) validam o token sozinhos com a mesma
// chave e devem espelhar estas regras: só HS256, issuer "medicalfield-auth",
// "exp" obrigatório e claims sub, role, name e registration_type.
package token

import (
	"errors"
	"fmt"
	"time"

	"github.com/golang-jwt/jwt/v5"
)

// Issuer é o valor do claim "iss" de todo token emitido pelo auth.
const Issuer = "medicalfield-auth"

// ErrInvalidToken cobre qualquer motivo de rejeição (assinatura, algoritmo,
// issuer, expiração, formato). O motivo detalhado fica no erro encadeado.
var ErrInvalidToken = errors.New("invalid token")

// Claims do JWT. "sub" (RegisteredClaims.Subject) é o registro do profissional.
type Claims struct {
	Role             string `json:"role"`
	Name             string `json:"name"`
	RegistrationType string `json:"registration_type"`
	jwt.RegisteredClaims
}

// Subject reúne os dados do profissional que vão para o token.
type Subject struct {
	Registration     string
	RegistrationType string
	Name             string
	Role             string
}

// Manager emite e valida tokens com uma chave HMAC compartilhada.
type Manager struct {
	secret []byte
	ttl    time.Duration
	now    func() time.Time // trocável nos testes
	parser *jwt.Parser
}

// NewManager cria um Manager. A validação do tamanho da chave fica na config.
func NewManager(secret []byte, ttl time.Duration) *Manager {
	m := &Manager{secret: secret, ttl: ttl, now: time.Now}
	m.parser = jwt.NewParser(
		jwt.WithValidMethods([]string{jwt.SigningMethodHS256.Alg()}), // barra "none", HS512, RS256...
		jwt.WithIssuer(Issuer),
		jwt.WithExpirationRequired(),
		jwt.WithIssuedAt(),
		jwt.WithTimeFunc(func() time.Time { return m.now() }),
	)
	return m
}

// TTL devolve a validade configurada dos tokens.
func (m *Manager) TTL() time.Duration { return m.ttl }

// Issue assina um token para o profissional e devolve também o instante de expiração.
func (m *Manager) Issue(s Subject) (string, time.Time, error) {
	now := m.now()
	expiresAt := now.Add(m.ttl)
	claims := Claims{
		Role:             s.Role,
		Name:             s.Name,
		RegistrationType: s.RegistrationType,
		RegisteredClaims: jwt.RegisteredClaims{
			Subject:   s.Registration,
			Issuer:    Issuer,
			IssuedAt:  jwt.NewNumericDate(now),
			ExpiresAt: jwt.NewNumericDate(expiresAt),
		},
	}
	raw, err := jwt.NewWithClaims(jwt.SigningMethodHS256, claims).SignedString(m.secret)
	if err != nil {
		return "", time.Time{}, fmt.Errorf("sign token: %w", err)
	}
	return raw, expiresAt, nil
}

// Validate confere assinatura, algoritmo, issuer e expiração e devolve os claims.
func (m *Manager) Validate(raw string) (*Claims, error) {
	claims := &Claims{}
	_, err := m.parser.ParseWithClaims(raw, claims, func(*jwt.Token) (any, error) {
		return m.secret, nil
	})
	if err != nil {
		return nil, fmt.Errorf("%w: %w", ErrInvalidToken, err)
	}
	if claims.Subject == "" {
		return nil, fmt.Errorf("%w: missing subject", ErrInvalidToken)
	}
	return claims, nil
}
