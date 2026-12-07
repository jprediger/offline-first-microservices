package br.univates.medicalfield.clinical.filter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * IP de quem chamou. Atrás do gateway, getRemoteAddr() é o Nginx: vale o X-Real-IP
 * que ele define, depois o primeiro do X-Forwarded-For. Confiar nesses headers é
 * seguro porque só o gateway alcança os serviços (rede interna do compose).
 */
final class ClientIp {

    private ClientIp() {
    }

    static String of(HttpServletRequest req) {
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.strip();
        }
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null) {
            String first = forwarded.split(",", 2)[0].strip();
            if (!first.isEmpty()) {
                return first;
            }
        }
        return req.getRemoteAddr();
    }
}
