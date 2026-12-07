package br.univates.medicalfield.clinical.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "health")
public class HealthController {

    @Operation(summary = "Health check", description = "Pública. Pelo gateway: `GET /health/clinical`.")
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "clinical");
    }
}
