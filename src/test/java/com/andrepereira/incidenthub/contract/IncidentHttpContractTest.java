package com.andrepereira.incidenthub.contract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;
import jakarta.servlet.Filter;
import org.springframework.mock.web.MockHttpSession;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
// Real application beans and service transactions; no repository mocks or test rollback.
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentHttpContractTest {
    @Autowired WebApplicationContext context;
    private final JsonMapper json = JsonMapper.builder().build();
    private MockMvc mvc;
    private JsonNode contract;
    private MockHttpSession session;
    private String csrfToken;
    private String csrfHeader;
    private static final String BASIC = "Basic " + Base64.getEncoder().encodeToString(
            "operator-test:test-operator-only".getBytes(java.nio.charset.StandardCharsets.UTF_8));

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        var result = mvc.perform(get("/api/csrf").header("Authorization", BASIC))
                .andExpect(status().isOk()).andReturn();
        session = (MockHttpSession) result.getRequest().getSession(false);
        var csrf = json.readTree(result.getResponse().getContentAsString());
        csrfToken = csrf.path("token").asString();
        csrfHeader = csrf.path("headerName").asString();
        contract = perform(get("/openapi.json"), 200);
    }

    @Test
    void servesThePackagedContractWithoutCredentials() throws Exception {
        try (var input = new ClassPathResource("static/openapi.json").getInputStream()) {
            var publicResult = mvc.perform(get("/openapi.json")).andExpect(status().isOk()).andReturn();
            assertEquals(json.readTree(input), json.readTree(publicResult.getResponse().getContentAsString()));
        }
        assertEquals("3.0.3", contract.path("openapi").asString());
    }

    @Test
    void documentedExamplesCompleteTheLifecycleThroughHttpAndPostgres() throws Exception {
        var request = createRequest();
        var created = perform(post("/api/incidents").content(request.toString()), 201);
        assertProperties("IncidentResponse", created);
        UUID.fromString(created.path("id").asString());
        assertEquals("OPEN", created.path("status").asString());
        assertTrue(created.path("resolvedAt").isNull());
        String path = "/api/incidents/" + created.path("code").asString();
        var persisted = perform(get(path), 200);
        assertEquals(created.path("id"), persisted.path("id"));
        assertEquals(request.path("title"), persisted.path("title"));
        assertTrue(perform(get(path + "/status-history"), 200).isEmpty());
        var emptyNotes = perform(get(path + "/notes"), 200);
        assertProperties("IncidentNotePageResponse", emptyNotes);
        assertEquals(0, emptyNotes.path("totalElements").asInt());

        var page = perform(get("/api/incidents").param("affectedService", request.path("affectedService").asString())
                .param("status", "OPEN").param("severity", "P2_HIGH").param("size", "1"), 200);
        assertProperties("IncidentPageResponse", page);
        assertEquals(1, page.path("totalElements").asInt());
        assertEquals(created.path("code"), page.path("content").get(0).path("code"));

        var noteRequest = example("/api/incidents/{code}/notes", "post");
        var note = perform(post(path + "/notes").content(noteRequest.toString()), 201);
        assertProperties("IncidentNoteResponse", note);
        assertEquals("operator-test", note.path("author").asString());
        var notes = perform(get(path + "/notes").param("size", "1"), 200);
        assertEquals(1, notes.path("totalElements").asInt());
        assertEquals(note.path("id"), notes.path("content").get(0).path("id"));
        assertEquals("operator-test", notes.path("content").get(0).path("author").asString());
        assertEquals(noteRequest.path("content"), notes.path("content").get(0).path("content"));
        assertEquals(persisted, perform(get(path), 200));

        var states = contract.at("/components/schemas/IncidentStatus/enum");
        JsonNode resolvedAt = null;
        for (int i = 1; i < states.size(); i++) {
            var update = json.createObjectNode().put("status", states.get(i).asString());
            var changed = perform(patch(path + "/status").content(update.toString()), 200);
            assertProperties("IncidentResponse", changed);
            assertEquals(states.get(i), changed.path("status"));
            if (states.get(i).asString().equals("RESOLVED")) resolvedAt = perform(get(path), 200).path("resolvedAt");
        }
        var closed = perform(get(path), 200);
        assertEquals("CLOSED", closed.path("status").asString());
        assertNotNull(resolvedAt);
        assertFalse(resolvedAt.isNull());
        assertEquals(resolvedAt, closed.path("resolvedAt"));
        var history = perform(get(path + "/status-history"), 200);
        assertEquals(5, history.size());
        long previousId = 0;
        for (int i = 0; i < history.size(); i++) {
            var event = history.get(i);
            assertProperties("IncidentStatusHistoryResponse", event);
            assertEquals(states.get(i), event.path("fromStatus"));
            assertEquals(states.get(i + 1), event.path("toStatus"));
            assertTrue(event.path("id").asLong() > previousId);
            previousId = event.path("id").asLong();
        }
        assertEquals(closed.path("updatedAt"), history.get(4).path("changedAt"));
        perform(post(path + "/notes").content(noteRequest.toString()), 201);
        assertEquals(closed, perform(get(path), 200));
        assertEquals(history, perform(get(path + "/status-history"), 200));
        assertEquals(2, perform(get(path + "/notes"), 200).path("totalElements").asInt());
        assertTrue(perform(get(path + "/notes").param("page", "2").param("size", "1"), 200)
                .path("content").isEmpty());
    }

    @Test
    void documentedErrorsHaveStableFieldsAndDoNotChangeState() throws Exception {
        var invalid = createRequest();
        invalid.put("title", " ");
        var validation = error(post("/api/incidents").content(invalid.toString()), 400, "/api/incidents");
        assertTrue(validation.path("fields").has("title"));
        error(post("/api/incidents").content("{"), 400, "/api/incidents");
        error(get("/api/incidents").param("status", "unknown"), 400, "/api/incidents");
        error(get("/api/incidents").param("size", "101"), 400, "/api/incidents");

        String path = "/api/incidents/" + perform(post("/api/incidents").content(createRequest().toString()), 201)
                .path("code").asString();
        var before = perform(get(path), 200);
        error(patch(path + "/status").content("{\"status\":\"RESOLVED\"}"), 409, path + "/status");
        error(patch(path + "/status").content("{\"status\":null}"), 400, path + "/status");
        error(post(path + "/notes").content("{\"content\":\" \"}"), 400, path + "/notes");
        error(get(path + "/notes").param("page", "-1"), 400, path + "/notes");
        assertEquals(before, perform(get(path), 200));
        assertTrue(perform(get(path + "/status-history"), 200).isEmpty());
        assertEquals(0, perform(get(path + "/notes"), 200).path("totalElements").asInt());

        String missing = "/api/incidents/missing-" + UUID.randomUUID();
        error(get(missing), 404, missing);
        error(get(missing + "/notes"), 404, missing + "/notes");
        error(get(missing + "/status-history"), 404, missing + "/status-history");
        error(post(missing + "/notes").content(example("/api/incidents/{code}/notes", "post").toString()),
                404, missing + "/notes");
        error(patch(missing + "/status").content(example("/api/incidents/{code}/status", "patch").toString()),
                404, missing + "/status");
    }

    @Test
    void noteAuthorComesFromAuthenticationAndCannotBeSuppliedByTheClient() throws Exception {
        String path = "/api/incidents/" + perform(post("/api/incidents").content(createRequest().toString()), 201)
                .path("code").asString();
        var result = perform(post(path + "/notes").header("X-Username", "forged")
                .content("{\"content\":\"Logs checked\",\"author\":\"forged\"}"), 201);
        assertEquals("operator-test", result.path("author").asString());
        var stored = perform(get(path + "/notes"), 200).path("content").get(0);
        assertEquals(result.path("id"), stored.path("id"));
        assertEquals("operator-test", stored.path("author").asString());
    }

    private ObjectNode createRequest() {
        var body = (ObjectNode) example("/api/incidents", "post").deepCopy();
        body.put("title", "HTTP contract " + UUID.randomUUID());
        body.put("affectedService", "Contract-" + UUID.randomUUID());
        return body;
    }

    private JsonNode example(String path, String method) {
        return contract.path("paths").path(path).path(method).path("requestBody")
                .path("content").path("application/json").path("example");
    }

    private JsonNode perform(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var result = mvc.perform(request.header("Authorization", BASIC).session(session).header(csrfHeader, csrfToken)
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(expected)).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode error(MockHttpServletRequestBuilder request, int expected, String path) throws Exception {
        var response = perform(request, expected);
        assertEquals(expected, response.path("status").asInt());
        assertEquals(path, response.path("path").asString());
        for (var field : contract.at("/components/schemas/ApiError/required")) {
            assertTrue(response.hasNonNull(field.asString()), field.asString());
        }
        return response;
    }

    private void assertProperties(String schema, JsonNode response) {
        var expected = contract.at("/components/schemas/" + schema + "/properties").properties().stream()
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        var actual = response.properties().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
        assertEquals(expected, actual, schema);
    }
}
