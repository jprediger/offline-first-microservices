package br.univates.medicalfield.clinical.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import br.univates.medicalfield.clinical.controller.ApiExceptionHandler;
import br.univates.medicalfield.clinical.domain.Medication;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;

class SyncControllerTest {

    static final AuthenticatedProfessional PROF = new AuthenticatedProfessional("RES0001", "rescuer", "Bruno", "rescuer");

    final SyncService sync = mock(SyncService.class);
    final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SyncController(sync))
            .setControllerAdvice(new ApiExceptionHandler()).build();

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b) {
        return b.requestAttr(AuthenticatedProfessional.ATTRIBUTE, PROF).contentType(MediaType.APPLICATION_JSON);
    }

    @Test
    void pushReadsSnakeCaseAndAnswersPerItem() throws Exception {
        UUID command = UUID.randomUUID();
        UUID patient = UUID.randomUUID();
        when(sync.push(any(), eq("RES0001"))).thenReturn(new PushResponse(List.of(
                new PushResult(command, "patient", patient, PushStatus.CONFLICT_RESOLVED, "server_kept", 3, null))));

        mvc.perform(authed(post("/sync/push")).content("""
                {"sent_at":"2026-12-07T15:00:00-03:00",
                 "items":[{"command_id":"%s","operation":"update","entity":"patient","entity_id":"%s",
                           "base_version":2,"modified_at":"2026-12-07T14:50:00-03:00",
                           "payload":{"name":"Ana","estimated_age":30}}]}
                """.formatted(command, patient)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].command_id").value(command.toString()))
                .andExpect(jsonPath("$.results[0].status").value("conflict_resolved"))
                .andExpect(jsonPath("$.results[0].outcome").value("server_kept"))
                .andExpect(jsonPath("$.results[0].server_version").value(3))
                .andExpect(jsonPath("$.results[0].message").doesNotExist());

        ArgumentCaptor<PushRequest> req = ArgumentCaptor.forClass(PushRequest.class);
        verify(sync).push(req.capture(), eq("RES0001"));
        PushItem item = req.getValue().items().getFirst();
        assertThat(req.getValue().sentAt()).isEqualTo(OffsetDateTime.parse("2026-12-07T15:00:00-03:00"));
        assertThat(item.baseVersion()).isEqualTo(2);
        assertThat(item.entityId()).isEqualTo(patient);
        assertThat(item.payload().get("estimated_age").asInt()).isEqualTo(30);
    }

    @Test
    void pullWithCursor() throws Exception {
        OffsetDateTime cursor = OffsetDateTime.parse("2026-12-07T13:00:00Z");
        when(sync.pull(any())).thenReturn(new PullResponse(cursor,
                List.of(new Medication(UUID.randomUUID(), "Adrenalina", "epinefrina", "Ampola", "intravenous", false)),
                List.of(), List.of()));

        mvc.perform(authed(get("/sync/pull").param("since", "2026-12-07T09:00:00-03:00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cursor").value("2026-12-07T13:00:00Z"))
                .andExpect(jsonPath("$.medications[0].active").value(false))
                .andExpect(jsonPath("$.patients").isArray())
                .andExpect(jsonPath("$.medical_records").isArray());

        verify(sync).pull(OffsetDateTime.parse("2026-12-07T09:00:00-03:00"));
    }

    @Test
    void pullWithoutSinceIsFullSnapshot() throws Exception {
        when(sync.pull(any())).thenReturn(new PullResponse(OffsetDateTime.now(), List.of(), List.of(), List.of()));
        mvc.perform(authed(get("/sync/pull"))).andExpect(status().isOk());
        verify(sync).pull(isNull());
    }

    @Test
    void invalidSinceIs400() throws Exception {
        mvc.perform(authed(get("/sync/pull").param("since", "ontem")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0]").value("since: must be an ISO-8601 timestamp with offset"));
    }
}
