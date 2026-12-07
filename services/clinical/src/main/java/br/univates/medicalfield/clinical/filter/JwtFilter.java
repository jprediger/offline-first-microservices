package br.univates.medicalfield.clinical.filter;

import java.io.IOException;
import java.util.Set;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.security.InvalidTokenException;
import br.univates.medicalfield.clinical.security.JwtValidator;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Elo que exige "Authorization: Bearer &lt;jwt&gt;" válido. Sem token ou com token
 * inválido, barra com 401 e a rota não roda; senão grava o profissional na requisição.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class JwtFilter extends OncePerRequestFilter {

    /** Rotas sem token (health e o OpenAPI lido pelo Scalar). Todo o resto do clinical é autenticado. */
    public static final Set<String> PUBLIC_PATHS = Set.of("/health", "/v3/api-docs");

    private final JwtValidator validator;

    public JwtFilter(JwtValidator validator) {
        this.validator = validator;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return PUBLIC_PATHS.contains(req.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String raw = bearerToken(req.getHeader("Authorization"));
        if (raw == null) {
            unauthorized(res, "missing bearer token");
            return;
        }
        AuthenticatedProfessional professional;
        try {
            professional = validator.validate(raw);
        } catch (InvalidTokenException e) {
            unauthorized(res, "invalid or expired token");
            return;
        }
        req.setAttribute(AuthenticatedProfessional.ATTRIBUTE, professional);
        chain.doFilter(req, res);
    }

    /** Extrai o token; o esquema "Bearer" é case-insensitive (RFC 6750). */
    public static String bearerToken(String header) {
        if (header == null) {
            return null;
        }
        int space = header.indexOf(' ');
        if (space < 0 || !header.substring(0, space).equalsIgnoreCase("Bearer")) {
            return null;
        }
        String token = header.substring(space + 1).strip();
        return token.isEmpty() ? null : token;
    }

    private static void unauthorized(HttpServletResponse res, String message) throws IOException {
        res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        res.setHeader("WWW-Authenticate", "Bearer realm=\"medicalfield\"");
        res.setContentType("application/json");
        res.setCharacterEncoding("UTF-8");
        // Mensagens fixas: não precisam de escape.
        res.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
