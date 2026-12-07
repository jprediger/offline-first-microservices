package br.univates.medicalfield.clinical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import br.univates.medicalfield.clinical.audit.AccessLogEntry;
import br.univates.medicalfield.clinical.controller.ApiExceptionHandler;
import br.univates.medicalfield.clinical.controller.PatientController;
import br.univates.medicalfield.clinical.domain.Fixtures;
import br.univates.medicalfield.clinical.domain.NewAssessment;
import br.univates.medicalfield.clinical.domain.NewEncounter;
import br.univates.medicalfield.clinical.filter.FilterTestSupport;
import br.univates.medicalfield.clinical.service.PatientService;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Casos levantados no code review do E3/E4. */
class ReviewFixesTest {

    private final List<AccessLogEntry> entries = new CopyOnWriteArrayList<>();

    @Test
    void failureAfterResponseCommittedKeepsSentStatus() {
        HttpServlet lateFailure = new HttpServlet() {
            @Override
            protected void service(HttpServletRequest req, HttpServletResponse res) throws java.io.IOException {
                res.setStatus(200);
                res.flushBuffer(); // resposta já enviada
                throw new IllegalStateException("boom");
            }
        };
        try {
            new MockFilterChain(lateFailure, FilterTestSupport.accessLog(entries::add, Clock.systemUTC()))
                    .doFilter(new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse());
        } catch (Exception expected) {
            // segue subindo
        }
        assertThat(entries).singleElement().extracting(AccessLogEntry::status).isEqualTo(200);
    }

    @Test
    void routeIsLoggedDecodedLikeTheOtherServices() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/prontuario/%30abc;jsessionid=x");
        new MockFilterChain(new HttpServlet() {
        }, FilterTestSupport.accessLog(entries::add, Clock.systemUTC())).doFilter(req, new MockHttpServletResponse());
        assertThat(entries).singleElement().extracting(AccessLogEntry::route).isEqualTo("/prontuario/0abc");
    }

    @Test
    void frameworkClientErrorsKeepTheirStatus() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PatientController(Mockito.mock(PatientService.class)))
                .setControllerAdvice(new ApiExceptionHandler()).build();
        // Sem o atributo do profissional (ServletRequestBindingException): 400, não 500.
        mvc.perform(post("/pessoa").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad request"));
    }

    @Test
    void decimalsBeyondColumnScaleAreRejected() {
        NewEncounter e = Fixtures.encounter();
        NewAssessment a = new NewAssessment(null, Fixtures.STARTED, null, null, 80, null, null,
                new BigDecimal("36.85"), null, null, null, null, null, null);
        NewEncounter bad = new NewEncounter(null, e.patientId(), e.startedAt(), null, new BigDecimal("-29.4671001"),
                new BigDecimal("-51.9613"), e.chiefComplaint(), e.triageProtocol(), e.triageColor(), null, null, null,
                null, List.of(a), List.of());
        assertThat(bad.validate()).containsExactlyInAnyOrder(
                "latitude: must have at most 6 decimal places",
                "assessments[0].temperature: must have at most 1 decimal place");
    }
}
