package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.exception.GlobalExceptionHandler;
import com.andrepereira.incidenthub.repository.*;
import com.andrepereira.incidenthub.service.IncidentNoteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.lang.reflect.Proxy;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IncidentNoteListEndpointTest {
    private static final String URL = "/api/incidents/INC-2026-00001/notes";
    private MockMvc mvc;
    private Optional<Incident> incident;
    private Pageable requestedPage;
    private int queries;
    private List<IncidentNote> entries;

    @BeforeEach
    void setUp() {
        var stored = new Incident("INC-2026-00001", "Queue stopped", "Failure",
                IncidentSeverity.P2_HIGH, "QueueHandler");
        ReflectionTestUtils.setField(stored, "id", UUID.randomUUID());
        incident = Optional.of(stored);
        entries = new ArrayList<>();
        queries = 0;
        var incidents = (IncidentRepository) Proxy.newProxyInstance(IncidentRepository.class.getClassLoader(),
                new Class<?>[]{IncidentRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findByCode")) return incident;
                    throw new UnsupportedOperationException(method.getName());
                });
        var notes = (IncidentNoteRepository) Proxy.newProxyInstance(IncidentNoteRepository.class.getClassLoader(),
                new Class<?>[]{IncidentNoteRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findByIncidentId")) {
                        assertEquals(stored.getId(), args[0]);
                        queries++;
                        requestedPage = (Pageable) args[1];
                        return new PageImpl<>(entries, requestedPage, entries.size());
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        mvc = MockMvcBuilders.standaloneSetup(new IncidentNoteController(new IncidentNoteService(incidents, notes)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void returnsDtosWithDefaultPagingAndStableChronologicalSort() throws Exception {
        var note = new IncidentNote(incident.orElseThrow(), "Logs checked", "operator-test");
        ReflectionTestUtils.setField(note, "id", 42L);
        entries.add(note);
        mvc.perform(get(URL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(42))
                .andExpect(jsonPath("$.content[0].content").value("Logs checked"))
                .andExpect(jsonPath("$.content[0].author").value("operator-test"))
                .andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].incident").doesNotExist())
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.totalPages").value(1));
        assertEquals(Sort.by(Sort.Direction.ASC, "createdAt", "id"), requestedPage.getSort());
    }

    @Test
    void returnsEmptyPageWithRequestedMetadata() throws Exception {
        mvc.perform(get(URL).param("page", "2").param("size", "100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.totalPages").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=-1", "size=101", "page=abc", "size=abc",
            "page=2147483647&size=100", "page=2147483648"})
    void rejectsInvalidPaginationBeforeQuery(String query) throws Exception {
        mvc.perform(get(URL + "?" + query)).andExpect(status().isBadRequest());
        assertEquals(0, queries);
    }

    @Test
    void missingIncidentReturns404BeforeQuery() throws Exception {
        incident = Optional.empty();
        mvc.perform(get(URL)).andExpect(status().isNotFound()).andExpect(jsonPath("$.path").value(URL));
        assertEquals(0, queries);
    }
}
