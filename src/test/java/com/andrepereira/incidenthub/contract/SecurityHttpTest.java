package com.andrepereira.incidenthub.contract;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class SecurityHttpTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    private MockMvc mvc;
    private MockHttpSession session;
    private String token;
    private String header;
    private final JsonMapper json = JsonMapper.builder().build();
    private static final String BODY = "{\"title\":\"Security test\",\"description\":\"Queue stopped\",\"severity\":\"P2_HIGH\",\"affectedService\":\"QueueHandler\"}";
    private static final String BASIC = basic("operator-test", "test-operator-only");

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        var result = mvc.perform(get("/api/csrf").header("Authorization", BASIC))
                .andExpect(status().isOk()).andReturn();
        session = (MockHttpSession) result.getRequest().getSession(false);
        var csrf = json.readTree(result.getResponse().getContentAsString());
        token = csrf.path("token").asString();
        header = csrf.path("headerName").asString();
        assertNotNull(session);
    }

    @Test
    void missingCredentialsReturnsJsonChallengeAndContractStaysPublic() throws Exception {
        mvc.perform(get("/api/incidents")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"IncidentHub\""))
                .andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.path").value("/api/incidents"));
        mvc.perform(get("/api/csrf")).andExpect(status().isUnauthorized());
        mvc.perform(get("/openapi.json")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").value("3.0.3"));
    }

    @Test
    void invalidCredentialsReturnSameGenericError() throws Exception {
        var wrongPassword = mvc.perform(get("/api/incidents").header("Authorization", basic("operator-test", "wrong")))
                .andExpect(status().isUnauthorized()).andReturn();
        var wrongUser = mvc.perform(get("/api/incidents").header("Authorization", basic("unknown", "wrong")))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(json.readTree(wrongPassword.getResponse().getContentAsString()).path("message"),
                json.readTree(wrongUser.getResponse().getContentAsString()).path("message"));
    }

    @Test
    void validSessionDoesNotReplaceBasicCredentials() throws Exception {
        mvc.perform(get("/api/incidents").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/incidents").session(session).header("Authorization", BASIC)).andExpect(status().isOk());
    }

    @Test
    void missingAndInvalidCsrfCannotWrite() throws Exception {
        long before = count();
        mvc.perform(post("/api/incidents").header("Authorization", BASIC).contentType("application/json").content(BODY))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mvc.perform(post("/api/incidents").header("Authorization", BASIC).session(session)
                .header(header, "wrong").contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        assertEquals(before, count());
    }

    @Test
    void tokenFromDifferentSessionCannotWrite() throws Exception {
        long before = count();
        mvc.perform(post("/api/incidents").header("Authorization", BASIC).session(new MockHttpSession())
                .header(header, token).contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        assertEquals(before, count());
    }

    @Test
    void csrfWithoutCredentialsCannotWrite() throws Exception {
        long before = count();
        mvc.perform(post("/api/incidents").session(session).header(header, token)
                .contentType("application/json").content(BODY)).andExpect(status().isUnauthorized());
        assertEquals(before, count());
    }

    @Test
    void validCredentialsAndRealCsrfCanCommitIncident() throws Exception {
        var result = mvc.perform(post("/api/incidents").header("Authorization", BASIC).session(session).header(header, token)
                .contentType("application/json").content(BODY)).andExpect(status().isCreated()).andReturn();
        String code = json.readTree(result.getResponse().getContentAsString()).path("code").asString();
        assertEquals(1, jdbc.queryForObject("select count(*) from incidents where code = ?", Integer.class, code));
    }


    @Test
    void viewerCanReadButCannotMutateEvenWithRealCsrfAndForgedRoleHeader() throws Exception {
        var created = mvc.perform(post("/api/incidents").header("Authorization", BASIC).session(session).header(header, token)
                .contentType("application/json").content(BODY)).andExpect(status().isCreated()).andReturn();
        String path = "/api/incidents/" + json.readTree(created.getResponse().getContentAsString()).path("code").asString();
        String viewer = basic("viewer-test", "test-viewer-only");
        var csrfResult = mvc.perform(get("/api/csrf").header("Authorization", viewer))
                .andExpect(status().isOk()).andReturn();
        var viewerSession = (MockHttpSession) csrfResult.getRequest().getSession(false);
        var csrf = json.readTree(csrfResult.getResponse().getContentAsString());
        String csrfName = csrf.path("headerName").asString();
        String csrfValue = csrf.path("token").asString();
        var before = mvc.perform(get(path).header("Authorization", viewer)).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/incidents").header("Authorization", viewer)).andExpect(status().isOk());
        mvc.perform(get(path + "/notes").header("Authorization", viewer)).andExpect(status().isOk());
        mvc.perform(get(path + "/status-history").header("Authorization", viewer)).andExpect(status().isOk());
        long countBefore = count();
        mvc.perform(post("/api/incidents").header("Authorization", viewer).session(viewerSession).header(csrfName, csrfValue)
                .contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(patch(path + "/status").header("Authorization", viewer).session(viewerSession).header(csrfName, csrfValue)
                .header("X-Role", "OPERATOR").contentType("application/json").content("{\"status\":\"INVESTIGATING\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mvc.perform(post(path + "/notes").header("Authorization", viewer).session(viewerSession).header(csrfName, csrfValue)
                .contentType("application/json").content("{\"content\":\"Not allowed\"}"))
                .andExpect(status().isForbidden());
        assertEquals(countBefore, count());
        var after = mvc.perform(get(path).header("Authorization", BASIC)).andExpect(status().isOk()).andReturn();
        assertEquals(json.readTree(before.getResponse().getContentAsString()), json.readTree(after.getResponse().getContentAsString()));
        assertEquals(0, jdbc.queryForObject("select count(*) from incident_notes n join incidents i on i.id=n.incident_id where i.code=?",
                Integer.class, json.readTree(created.getResponse().getContentAsString()).path("code").asString()));
        mvc.perform(get(path + "/status-history").header("Authorization", viewer))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void operatorCannotUseUnlistedPathsOrMethods() throws Exception {
        long before = count();
        mvc.perform(get("/api/admin").header("Authorization", BASIC)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/incidents/unknown").header("Authorization", BASIC).session(session).header(header, token))
                .andExpect(status().isForbidden());
        assertEquals(before, count());
    }


    @Test
    void identityRequiresCredentialsAndOnlyReturnsCurrentOperator() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", BASIC))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("operator-test"))
                .andExpect(jsonPath("$.roles.length()").value(1)).andExpect(jsonPath("$.roles[0]").value("OPERATOR"))
                .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void viewerIdentityCannotBeChangedByHeadersAndEndpointIsReadOnly() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", basic("viewer-test", "test-viewer-only"))
                .header("X-Username", "operator-test").header("X-Role", "OPERATOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("viewer-test"))
                .andExpect(jsonPath("$.roles.length()").value(1)).andExpect(jsonPath("$.roles[0]").value("VIEWER"));
        mvc.perform(post("/api/me").header("Authorization", BASIC).session(session).header(header, token))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthIsPublicMinimalAndOtherManagementPathsStayDenied() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}"))
                .andExpect(jsonPath("$.groups").doesNotExist()).andExpect(jsonPath("$.components").doesNotExist()).andExpect(jsonPath("$.details").doesNotExist());
        mvc.perform(head("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env").header("Authorization", BASIC)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/health/db").header("Authorization", BASIC)).andExpect(status().isForbidden());
        mvc.perform(post("/actuator/health").header("Authorization", BASIC).session(session).header(header, token))
                .andExpect(status().isForbidden());
    }

    private long count() { return jdbc.queryForObject("select count(*) from incidents", Long.class); }
    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
