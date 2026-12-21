package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.exception.GlobalExceptionHandler;
import com.andrepereira.incidenthub.repository.*;
import com.andrepereira.incidenthub.service.IncidentNoteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.lang.reflect.Proxy;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IncidentNoteEndpointTest {
    private static final String URL = "/api/incidents/INC-2026-00001/notes";
    private MockMvc mvc;
    private Optional<Incident> incident;
    private int writes;

    @BeforeEach
    void setUp() {
        writes = 0;
        incident = Optional.of(new Incident("INC-2026-00001", "Queue stopped", "Failure",
                IncidentSeverity.P2_HIGH, "QueueHandler"));
        var incidents = (IncidentRepository) Proxy.newProxyInstance(IncidentRepository.class.getClassLoader(),
                new Class<?>[]{IncidentRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findByCode")) return incident;
                    throw new UnsupportedOperationException(method.getName());
                });
        var notes = (IncidentNoteRepository) Proxy.newProxyInstance(IncidentNoteRepository.class.getClassLoader(),
                new Class<?>[]{IncidentNoteRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("save")) {
                        writes++;
                        ReflectionTestUtils.setField(args[0], "id", 42L);
                        return args[0];
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        mvc = MockMvcBuilders.standaloneSetup(new IncidentNoteController(new IncidentNoteService(incidents, notes)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void createsTrimmedNoteWithTimestampWithoutExposingEntity() throws Exception {
        mvc.perform(post(URL).principal(() -> "operator-test").contentType("application/json").content("{\"content\":\"  Logs conferidos  \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.content").value("Logs conferidos"))
                .andExpect(jsonPath("$.author").value("operator-test"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.incident").doesNotExist());
        assertEquals(1, writes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"content\":null}", "{\"content\":\"\"}", "{\"content\":\" \"}"})
    void rejectsMissingNullOrBlankContent(String json) throws Exception {
        mvc.perform(post(URL).principal(() -> "operator-test").contentType("application/json").content(json))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.content").exists());
        assertEquals(0, writes);
    }

    @Test
    void acceptsLimitAndRejectsOversizedContentBeforeSaving() throws Exception {
        mvc.perform(post(URL).principal(() -> "operator-test").contentType("application/json").content("{\"content\":\"" + "x".repeat(5000) + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post(URL).principal(() -> "operator-test").contentType("application/json").content("{\"content\":\"" + "x".repeat(5001) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.content").exists());
        assertEquals(1, writes);
    }

    @Test
    void rejectsInvalidJson() throws Exception {
        mvc.perform(post(URL).principal(() -> "operator-test").contentType("application/json").content("{"))
                .andExpect(status().isBadRequest());
        assertEquals(0, writes);
    }

    @Test
    void missingIncidentDoesNotSaveNote() throws Exception {
        incident = Optional.empty();
        mvc.perform(post(URL).principal(() -> "operator-test").contentType("application/json").content("{\"content\":\"Logs conferidos\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.path").value(URL));
        assertEquals(0, writes);
    }
}
