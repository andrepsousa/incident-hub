package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.exception.GlobalExceptionHandler;
import com.andrepereira.incidenthub.repository.IncidentRepository;
import com.andrepereira.incidenthub.repository.IncidentStatusHistoryRepository;
import com.andrepereira.incidenthub.service.IncidentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.lang.reflect.Proxy;
import java.util.*;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IncidentStatusHistoryEndpointTest {
    private static final String CODE = "INC-2026-00001";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private MockMvc mvc;
    private Incident incident;
    private Optional<Incident> storedIncident;
    private List<IncidentStatusHistory> entries;
    private int historyQueries;

    @BeforeEach
    void setUp() {
        incident = new Incident(CODE, "Queue stopped", "No messages consumed",
                IncidentSeverity.P2_HIGH, "QueueHandler");
        ReflectionTestUtils.setField(incident, "id", ID);
        storedIncident = Optional.of(incident);
        entries = new ArrayList<>();
        historyQueries = 0;
        var repository = (IncidentRepository) Proxy.newProxyInstance(
                IncidentRepository.class.getClassLoader(), new Class<?>[]{IncidentRepository.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("findByCode")) {
                        assertEquals(CODE, args[0]);
                        return storedIncident;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        var historyRepository = (IncidentStatusHistoryRepository) Proxy.newProxyInstance(
                IncidentStatusHistoryRepository.class.getClassLoader(),
                new Class<?>[]{IncidentStatusHistoryRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findByIncidentIdOrderByIdAsc")) {
                        assertEquals(ID, args[0]);
                        historyQueries++;
                        return entries;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        mvc = MockMvcBuilders.standaloneSetup(new IncidentController(new IncidentService(repository, historyRepository)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void returnsHistoryAsOrderedDtos() throws Exception {
        incident.changeStatus(IncidentStatus.INVESTIGATING);
        var first = new IncidentStatusHistory(incident, IncidentStatus.OPEN);
        ReflectionTestUtils.setField(first, "id", 3L);
        ReflectionTestUtils.setField(first, "changedAt", LocalDateTime.of(2026, 12, 17, 10, 0));
        incident.changeStatus(IncidentStatus.IDENTIFIED);
        var second = new IncidentStatusHistory(incident, IncidentStatus.INVESTIGATING);
        ReflectionTestUtils.setField(second, "id", 7L);
        ReflectionTestUtils.setField(second, "changedAt", first.getChangedAt());
        entries.addAll(List.of(first, second));
        mvc.perform(get("/api/incidents/{code}/status-history", CODE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(3))
                .andExpect(jsonPath("$[0].fromStatus").value("OPEN"))
                .andExpect(jsonPath("$[0].toStatus").value("INVESTIGATING"))
                .andExpect(jsonPath("$[0].changedAt").value("2026-12-17T10:00:00"))
                .andExpect(jsonPath("$[1].id").value(7))
                .andExpect(jsonPath("$[1].fromStatus").value("INVESTIGATING"))
                .andExpect(jsonPath("$[1].toStatus").value("IDENTIFIED"))
                .andExpect(jsonPath("$[0].incident").doesNotExist());
        assertEquals(1, historyQueries);
    }

    @Test
    void returnsEmptyHistoryForIncidentWithoutTransitions() throws Exception {
        mvc.perform(get("/api/incidents/{code}/status-history", CODE))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void returnsNotFoundForUnknownIncidentBeforeQueryingHistory() throws Exception {
        storedIncident = Optional.empty();
        mvc.perform(get("/api/incidents/{code}/status-history", CODE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Incident not found: " + CODE))
                .andExpect(jsonPath("$.path").value("/api/incidents/" + CODE + "/status-history"));
        assertEquals(0, historyQueries);
    }
}
