package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.domain.Incident;
import com.andrepereira.incidenthub.exception.GlobalExceptionHandler;
import com.andrepereira.incidenthub.repository.IncidentRepository;
import com.andrepereira.incidenthub.service.IncidentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IncidentListEndpointTest {
    private MockMvc mvc;
    private Pageable requested;

    @BeforeEach
    void setUp() {
        requested = null;
        var repository = (IncidentRepository) Proxy.newProxyInstance(
                IncidentRepository.class.getClassLoader(), new Class<?>[]{IncidentRepository.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("findAll") && args.length == 2 && args[1] instanceof Pageable pageable) {
                        requested = pageable;
                        return new PageImpl<Incident>(List.of(), pageable, 0);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        mvc = MockMvcBuilders.standaloneSetup(new IncidentController(new IncidentService(repository, null)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void usesBoundedDefaultsAndStableOrdering() throws Exception {
        mvc.perform(get("/api/incidents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt", "id"), requested.getSort());
    }

    @Test
    void acceptsCustomPageAndMaximumSize() throws Exception {
        mvc.perform(get("/api/incidents").param("page", "2").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(100));
        assertEquals(200, requested.getOffset());
    }

    @Test
    void acceptsCombinedFilters() throws Exception {
        mvc.perform(get("/api/incidents").param("status", "OPEN")
                        .param("severity", "P1_CRITICAL").param("affectedService", "QueueHandler"))
                .andExpect(status().isOk());
        assertNotNull(requested);
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=UNKNOWN", "severity=HIGH", "affectedService=   ", "affectedService="})
    void rejectsInvalidFiltersBeforeQuerying(String query) throws Exception {
        String[] parts = query.split("=", 2);
        mvc.perform(get("/api/incidents").param(parts[0], parts[1]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        assertNull(requested);
    }

    @Test
    void rejectsOversizedServiceName() throws Exception {
        mvc.perform(get("/api/incidents").param("affectedService", "x".repeat(101)))
                .andExpect(status().isBadRequest());
        assertNull(requested);
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=-1", "size=101", "page=abc", "size=2147483648", "page=2147483647"})
    void rejectsInvalidPaginationBeforeQuerying(String query) throws Exception {
        String[] parts = query.split("=");
        mvc.perform(get("/api/incidents").param(parts[0], parts[1]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value("/api/incidents"));
        assertNull(requested);
    }
}
