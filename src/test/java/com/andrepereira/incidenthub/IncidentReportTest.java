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
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired IncidentService incidents;
    @Autowired WebApplicationContext context;

    @Test
    void resolutionUsesPersistedDurationsIncludingClosedAndExcludesInvalidSamples() {
        String name = "Timing-" + UUID.randomUUID();
        var ids = java.util.stream.IntStream.range(0, 4).mapToObj(n -> incidents.create(
                new CreateIncidentRequest("Timing", "Failure", IncidentSeverity.P2_HIGH, name)).id()).toList();
        jdbc.update("update incidents set status='RESOLVED', created_at=timestamp '2026-12-24 10:00:00', resolved_at=timestamp '2026-12-24 10:01:00.5' where id=?", ids.get(0));
        jdbc.update("update incidents set status='CLOSED', created_at=timestamp '2026-12-24 10:00:00', resolved_at=timestamp '2026-12-24 10:03:00.5' where id=?", ids.get(1));
        jdbc.update("update incidents set status='RESOLVED', created_at=timestamp '2026-12-24 10:00:00', resolved_at=timestamp '2026-12-24 09:00:00' where id=?", ids.get(2));
        jdbc.update("update incidents set resolved_at=timestamp '2026-12-24 11:00:00' where id=?", ids.get(3));
        var result = reports.resolution("  " + name.toUpperCase(Locale.ROOT) + "  ");
        assertEquals(2, result.resolvedCount());
        assertEquals(0, new java.math.BigDecimal("120.5").compareTo(result.averageSeconds()));
        assertEquals(0, new java.math.BigDecimal("60.5").compareTo(result.minimumSeconds()));
        assertEquals(0, new java.math.BigDecimal("180.5").compareTo(result.maximumSeconds()));
        assertEquals(4, reports.summary(name).total());
    }

    @Test
    void resolutionReturnsNullDurationsWithoutSamplesAndRejectsInvalidFilter() {
        var result = reports.resolution("Missing-" + UUID.randomUUID());
        assertEquals(0, result.resolvedCount());
        assertNull(result.averageSeconds());
        assertNull(result.minimumSeconds());
        assertNull(result.maximumSeconds());
        assertThrows(InvalidIncidentQueryException.class, () -> reports.resolution(" "));
    }

    @Test
    void resolutionRequiresAuthenticationAndAllowsBothReadRoles() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        mvc.perform(get("/api/reports/resolution")).andExpect(status().isUnauthorized());
        for (String credentials : List.of("viewer-test:test-viewer-only", "operator-test:test-operator-only")) {
            String basic = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/resolution").param("affectedService", "missing-" + UUID.randomUUID()).header("Authorization", basic))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.resolvedCount").value(0))
                    .andExpect(content().json("{\"resolvedCount\":0,\"averageSeconds\":null,\"minimumSeconds\":null,\"maximumSeconds\":null}"));
            mvc.perform(get("/api/reports/resolution").param("affectedService", " ").header("Authorization", basic))
                    .andExpect(status().isBadRequest());
        }
    }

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
