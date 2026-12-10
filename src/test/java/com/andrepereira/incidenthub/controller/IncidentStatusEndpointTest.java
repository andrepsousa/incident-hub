package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.domain.Incident;
import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.exception.GlobalExceptionHandler;
import com.andrepereira.incidenthub.repository.IncidentRepository;
import com.andrepereira.incidenthub.service.IncidentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;
import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IncidentStatusEndpointTest {

    private static final String CODE = "INC-2026-00001";
    private IncidentRepository repository;
    private Incident incident;
    private MockMvc mvc;
    private Optional<Incident> storedIncident;
    private int repositoryCalls;

    @BeforeEach
    void setUp() {
        incident = new Incident(CODE, "Queue stopped", "No messages consumed",
                IncidentSeverity.P2_HIGH, "QueueHandler");
        storedIncident = Optional.of(incident);
        repository = (IncidentRepository) Proxy.newProxyInstance(
                IncidentRepository.class.getClassLoader(), new Class<?>[]{IncidentRepository.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("findByCodeForUpdate")) {
                        assertEquals(CODE, args[0]);
                        repositoryCalls++;
                        return storedIncident;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        mvc = MockMvcBuilders.standaloneSetup(new IncidentController(new IncidentService(repository)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void updatesStatusAndReturnsIncident() throws Exception {
        mvc.perform(patch("/api/incidents/{code}/status", CODE)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INVESTIGATING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(CODE))
                .andExpect(jsonPath("$.status").value("INVESTIGATING"));
        assertEquals(IncidentStatus.INVESTIGATING, incident.getStatus());
        assertEquals(1, repositoryCalls);
    }

    @Test
    void returnsConflictForInvalidTransition() throws Exception {
        mvc.perform(patch("/api/incidents/{code}/status", CODE)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Invalid incident status transition: OPEN -> RESOLVED"))
                .andExpect(jsonPath("$.path").value("/api/incidents/" + CODE + "/status"));
        assertEquals(IncidentStatus.OPEN, incident.getStatus());
    }

    @Test
    void returnsNotFoundForUnknownIncident() throws Exception {
        storedIncident = Optional.empty();
        mvc.perform(patch("/api/incidents/{code}/status", CODE)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INVESTIGATING\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Incident not found: " + CODE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\":null}", "{\"status\":\"UNKNOWN\"}", "{", ""})
    void rejectsInvalidPayloadBeforeCallingRepository(String payload) throws Exception {
        mvc.perform(patch("/api/incidents/{code}/status", CODE)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value("/api/incidents/" + CODE + "/status"));
        assertEquals(0, repositoryCalls);
    }
}
