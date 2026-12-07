package br.univates.medicalfield.clinical.sync;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import br.univates.medicalfield.clinical.error.ValidationException;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;

@RestController
public class SyncController {

    private final SyncService sync;

    public SyncController(SyncService sync) {
        this.sync = sync;
    }

    /** Lote de comandos feitos offline. Sempre 200: o desfecho vai item a item. */
    @PostMapping("/sync/push")
    public PushResponse push(@RequestBody PushRequest body,
            @RequestAttribute(AuthenticatedProfessional.ATTRIBUTE) AuthenticatedProfessional professional) {
        return sync.push(body, professional.registration());
    }

    /** ?since= é o cursor devolvido pelo pull anterior; sem ele, vem tudo. */
    @GetMapping("/sync/pull")
    public PullResponse pull(@RequestParam(name = "since", required = false) String since) {
        return sync.pull(parseSince(since));
    }

    private static OffsetDateTime parseSince(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            // "+03:00" sem escape na URL chega como espaço.
            return OffsetDateTime.parse(raw.strip().replace(' ', '+'));
        } catch (DateTimeParseException e) {
            throw new ValidationException(List.of("since: must be an ISO-8601 timestamp with offset"));
        }
    }
}
