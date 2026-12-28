package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.dto.*;
import com.andrepereira.incidenthub.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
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
class IncidentBacklogTest {
    @Autowired IncidentReportService reports;
    @Autowired IncidentService incidents;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext context;

    @Test
    void backlogUsesCurrentUnresolvedStatusesAndPreservesStoredRows() {
        String service = "Backlog-" + UUID.randomUUID();
        for (var status : IncidentStatus.values()) {
            var incident = incidents.create(new CreateIncidentRequest(status.name(), "Failure", IncidentSeverity.P1_CRITICAL, service));
            // Status, not presence/absence of resolvedAt, defines backlog membership.
            jdbc.update("update incidents set status=?,resolved_at=timestamp '2026-12-28 09:00:00' where id=?",status.name(),incident.id());
        }
        incidents.create(new CreateIncidentRequest("Other", "Failure", IncidentSeverity.P4_LOW, service + "-other"));
        var before = jdbc.queryForList("select * from incidents where affected_service=? order by code",service);
        var result = reports.backlog("  " + service.toUpperCase(Locale.ROOT) + "  ",null,null);
        assertEquals(4, result.total());
        for (var status : IncidentStatus.values()) {
            assertEquals(status == IncidentStatus.RESOLVED || status == IncidentStatus.CLOSED ? 0L : 1L,
                    result.byStatus().get(status));
        }
        assertEquals(4L, result.bySeverity().get(IncidentSeverity.P1_CRITICAL));
        assertEquals(0L, result.bySeverity().get(IncidentSeverity.P4_LOW));
        assertEquals(6, result.byStatus().size());
        assertEquals(4, result.bySeverity().size());
        assertEquals(result.total(),result.byStatus().values().stream().mapToLong(Long::longValue).sum());
        assertEquals(result.total(),result.bySeverity().values().stream().mapToLong(Long::longValue).sum());
        assertEquals(6, reports.summary(service).total());
        assertEquals(before,jdbc.queryForList("select * from incidents where affected_service=? order by code",service));
    }

    @Test
    void backlogAppliesHalfOpenCreationWindowAndHandlesEmptyResults() {
        String service = "Backlog-window-" + UUID.randomUUID();
        for (int hour=10; hour<=12; hour++) {
            var incident = incidents.create(new CreateIncidentRequest("Window", "Failure", IncidentSeverity.P2_HIGH, service));
            jdbc.update("update incidents set created_at=?::timestamp where id=?","2026-12-28 " + hour + ":00:00",incident.id());
        }
        assertEquals(1, reports.backlog(service,"2026-12-28T11:00:00","2026-12-28T12:00:00").total());
        assertEquals(2, reports.backlog(service,null,"2026-12-28T12:00:00").total());
        assertEquals(2, reports.backlog(service,"2026-12-28T11:00:00",null).total());
        var empty = reports.backlog(service,"2027-01-01T00:00:00",null);
        assertEquals(0,empty.total());
        assertTrue(empty.byStatus().values().stream().allMatch(n -> n == 0));
        assertTrue(empty.bySeverity().values().stream().allMatch(n -> n == 0));
    }

    @Test
    void backlogRequiresAuthenticationAndAllowsBothReadRoles() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
        mvc.perform(get("/api/reports/backlog")).andExpect(status().isUnauthorized());
        for (String credentials : List.of("viewer-test:test-viewer-only","operator-test:test-operator-only")) {
            String basic = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/backlog").header("Authorization",basic).param("affectedService","missing-"+UUID.randomUUID()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                    .andExpect(jsonPath("$.byStatus.RESOLVED").value(0));
            for (String value : List.of("", "bad", "2026-12-28T10:00:00Z", "2026-02-30T10:00:00")) {
                mvc.perform(get("/api/reports/backlog").header("Authorization",basic).param("createdFrom",value))
                        .andExpect(status().isBadRequest());
            }
            mvc.perform(get("/api/reports/backlog").header("Authorization",basic).param("affectedService"," "))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/reports/backlog").header("Authorization",basic)
                    .param("createdFrom","2026-12-28T10:00:00").param("createdBefore","2026-12-28T10:00:00"))
                    .andExpect(status().isBadRequest());
        }
    }
}
