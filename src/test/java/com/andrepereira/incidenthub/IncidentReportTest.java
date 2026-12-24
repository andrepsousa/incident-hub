package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.dto.*;
import com.andrepereira.incidenthub.service.*;
import com.andrepereira.incidenthub.exception.InvalidIncidentQueryException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import jakarta.servlet.Filter;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentReportTest {
    @Autowired IncidentReportService reports;
    @Autowired IncidentService incidents;
    @Autowired WebApplicationContext context;

    @Test
    void aggregatesPersistedRowsAndFiltersBeforeCounting() {
        String name = "Report-" + UUID.randomUUID();
        incidents.create(new CreateIncidentRequest("One", "Failure", IncidentSeverity.P1_CRITICAL, name));
        var second = incidents.create(new CreateIncidentRequest("Two", "Failure", IncidentSeverity.P2_HIGH, name));
        incidents.updateStatus(second.code(), new UpdateIncidentStatusRequest(IncidentStatus.INVESTIGATING));
        incidents.create(new CreateIncidentRequest("Other", "Failure", IncidentSeverity.P4_LOW, name + "-other"));
        var result = reports.summary("  " + name.toUpperCase(Locale.ROOT) + "  ");
        assertEquals(2, result.total());
        assertEquals(1L, result.byStatus().get(IncidentStatus.OPEN));
        assertEquals(1L, result.byStatus().get(IncidentStatus.INVESTIGATING));
        assertEquals(0L, result.byStatus().get(IncidentStatus.CLOSED));
        assertEquals(1L, result.bySeverity().get(IncidentSeverity.P1_CRITICAL));
        assertEquals(0L, result.bySeverity().get(IncidentSeverity.P4_LOW));
        assertEquals(6, result.byStatus().size());
        assertEquals(4, result.bySeverity().size());
        assertEquals(result.total(), result.byStatus().values().stream().mapToLong(Long::longValue).sum());
        assertEquals(result.total(), result.bySeverity().values().stream().mapToLong(Long::longValue).sum());
        assertTrue(reports.summary(null).total() >= 3);
    }

    @Test
    void emptyAndInvalidFiltersAreHandled() {
        var result = reports.summary("Missing-" + UUID.randomUUID());
        assertEquals(0, result.total());
        assertTrue(result.byStatus().values().stream().allMatch(n -> n == 0));
        assertThrows(InvalidIncidentQueryException.class, () -> reports.summary(" "));
        assertThrows(InvalidIncidentQueryException.class, () -> reports.summary("x".repeat(101)));
    }

    @Test
    void summaryUsesRealAuthenticationAndReturnsJson() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        mvc.perform(get("/api/reports/summary")).andExpect(status().isUnauthorized());
        for (String credentials : List.of("viewer-test:test-viewer-only", "operator-test:test-operator-only")) {
            String basic = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/summary").param("affectedService", "missing-" + UUID.randomUUID()).header("Authorization", basic))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                    .andExpect(jsonPath("$.byStatus.OPEN").value(0));
            mvc.perform(get("/api/reports/summary").param("affectedService", " ").header("Authorization", basic))
                    .andExpect(status().isBadRequest());
        }
    }
}
