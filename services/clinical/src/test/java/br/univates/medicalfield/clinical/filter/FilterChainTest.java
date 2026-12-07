package br.univates.medicalfield.clinical.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import br.univates.medicalfield.clinical.audit.AccessLogEntry;
import br.univates.medicalfield.clinical.security.AuthenticatedProfessional;
import br.univates.medicalfield.clinical.security.JwtTestTokens;
import br.univates.medicalfield.clinical.security.JwtValidator;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** A cadeia RequestId → AccessLog → JWT → rota, montada como no Tomcat. */
class FilterChainTest {

    private static final String UUID_V4 = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$";

    private final List<AccessLogEntry> entries = new CopyOnWriteArrayList<>();
    private final AtomicReference<AuthenticatedProfessional> seenByRoute = new AtomicReference<>();
    private final AtomicReference<String> requestIdSeenByRoute = new AtomicReference<>();

    private final HttpServlet route = new HttpServlet() {
        @Override
        protected void service(HttpServletRequest req, HttpServletResponse res) {
            seenByRoute.set((AuthenticatedProfessional) req.getAttribute(AuthenticatedProfessional.ATTRIBUTE));
            requestIdSeenByRoute.set((String) req.getAttribute(RequestIdFilter.ATTRIBUTE));
            res.setStatus(201);
        }
    };

    private MockHttpServletResponse run(MockHttpServletRequest req) throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        Clock clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC);
        new MockFilterChain(route,
                new RequestIdFilter(),
                new AccessLogFilter("clinical", entries::add, clock),
                new JwtFilter(new JwtValidator(JwtTestTokens.SECRET)))
                .doFilter(req, res);
        return res;
    }

    @Test
    void withoutTokenReturns401AndIsStillLogged() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/prontuario");
        MockHttpServletResponse res = run(req);

        assertThat(res.getStatus()).isEqualTo(401);
        assertThat(res.getContentType()).startsWith("application/json");
        assertThat(res.getContentAsString()).contains("\"error\"");
        assertThat(res.getHeader("WWW-Authenticate")).startsWith("Bearer");
        assertThat(seenByRoute.get()).as("a rota não pode rodar").isNull();
        assertThat(requestIdSeenByRoute.get()).isNull();

        assertThat(entries).hasSize(1);
        AccessLogEntry e = entries.getFirst();
        assertThat(e.status()).isEqualTo(401);
        assertThat(e.professionalId()).isNull();
        assertThat(e.requestId()).matches(UUID_V4).isEqualTo(res.getHeader("X-Request-ID"));
    }

    @Test
    void validTokenReachesRouteAndLogsProfessional() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/atendimento");
        req.setQueryString("debug=1");
        req.addHeader("Authorization", "Bearer " + JwtTestTokens.valid("CRM12345"));
        req.addHeader("X-Request-ID", "gw-req-1");
        req.addHeader("X-Real-IP", "10.0.0.15");
        req.setRemoteAddr("172.18.0.2");

        MockHttpServletResponse res = run(req);

        assertThat(res.getStatus()).isEqualTo(201);
        assertThat(seenByRoute.get().registration()).isEqualTo("CRM12345");
        assertThat(requestIdSeenByRoute.get()).isEqualTo("gw-req-1");
        assertThat(entries).singleElement().satisfies(e -> {
            assertThat(e.timestamp()).isEqualTo(Instant.parse("2026-12-07T12:00:00Z"));
            assertThat(e.service()).isEqualTo("clinical");
            assertThat(e.source()).isEqualTo("server");
            assertThat(e.ip()).isEqualTo("10.0.0.15");
            assertThat(e.professionalId()).isEqualTo("CRM12345");
            assertThat(e.method()).isEqualTo("POST");
            assertThat(e.route()).isEqualTo("/atendimento");
            assertThat(e.status()).isEqualTo(201);
            assertThat(e.requestId()).isEqualTo("gw-req-1");
        });
    }

    @Test
    void lowercaseBearerSchemeIsAccepted() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/medicamento");
        req.addHeader("Authorization", "bearer " + JwtTestTokens.valid("CRM12345"));
        assertThat(run(req).getStatus()).isEqualTo(201);
    }

    @ParameterizedTest
    @CsvSource({"Basic abc", "Bearer", "Bearer ", "Bearer abc.def.ghi"})
    void badAuthorizationHeadersAreRejected(String header) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/medicamento");
        req.addHeader("Authorization", header);
        assertThat(run(req).getStatus()).isEqualTo(401);
        assertThat(entries).singleElement().extracting(AccessLogEntry::status).isEqualTo(401);
    }

    @Test
    void healthIsPublicButLogged() throws Exception {
        MockHttpServletResponse res = run(new MockHttpServletRequest("GET", "/health"));
        assertThat(res.getStatus()).isEqualTo(201);
        assertThat(entries).singleElement().extracting(AccessLogEntry::route).isEqualTo("/health");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "abc def|false",
            "'abc\ndef'|false",
            "6f1c2c1e-0000-4000-8000-000000000000|true",
            "0123456789abcdef0123456789abcdef|true"})
    void requestIdIsReusedOnlyWhenSafe(String incoming, boolean reused) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/health");
        req.addHeader("X-Request-ID", incoming);
        run(req);
        String logged = entries.getFirst().requestId();
        if (reused) {
            assertThat(logged).isEqualTo(incoming);
        } else {
            assertThat(logged).matches(UUID_V4);
        }
    }

    @Test
    void routeExceptionIsLoggedAs500AndRethrown() {
        HttpServlet failing = new HttpServlet() {
            @Override
            protected void service(HttpServletRequest req, HttpServletResponse res) {
                throw new IllegalStateException("boom");
            }
        };
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/health");
        try {
            new MockFilterChain(failing, new RequestIdFilter(), new AccessLogFilter("clinical", entries::add, Clock.systemUTC()))
                    .doFilter(req, new MockHttpServletResponse());
        } catch (Exception expected) {
            // segue subindo para o Tomcat
        }
        assertThat(entries).singleElement().extracting(AccessLogEntry::status).isEqualTo(500);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = {
            "10.0.0.15|1.1.1.1|172.18.0.5|10.0.0.15",
            "null|203.0.113.9, 172.18.0.2|172.18.0.5|203.0.113.9",
            "null|null|192.168.1.10|192.168.1.10"})
    void clientIp(String realIp, String forwarded, String remote, String expected) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        if (realIp != null) {
            req.addHeader("X-Real-IP", realIp);
        }
        if (forwarded != null) {
            req.addHeader("X-Forwarded-For", forwarded);
        }
        req.setRemoteAddr(remote);
        assertThat(ClientIp.of(req)).isEqualTo(expected);
    }
}
