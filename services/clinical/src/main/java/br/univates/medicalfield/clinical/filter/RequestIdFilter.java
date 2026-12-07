package br.univates.medicalfield.clinical.filter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Primeiro elo: reaproveita o X-Request-ID do gateway se for seguro, senão gera um
 * UUID v4. Guarda como atributo da requisição e devolve no header da resposta.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-ID";
    public static final String ATTRIBUTE = "medicalfield.requestId";

    /** Mesma regra do auth: 1 a 128 caracteres seguros para log e header. */
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** O id recebido, se for seguro; senão um UUID v4 novo. Também usado pelo interceptor gRPC. */
    public static String accept(String incoming) {
        return incoming != null && SAFE.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String id = accept(req.getHeader(HEADER));
        req.setAttribute(ATTRIBUTE, id);
        res.setHeader(HEADER, id);
        chain.doFilter(req, res);
    }
}
