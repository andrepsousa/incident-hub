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
    void reportWindowsRejectOutOfRangeYearsBeforeJdbc() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        String basic = "Basic " + Base64.getEncoder().encodeToString("viewer-test:test-viewer-only".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (String route : List.of("summary","resolution","services","backlog","backlog-age","backlog-oldest")) {
            for (String parameter : List.of("createdFrom","createdBefore")) {
                for (String date : List.of("0000-01-01T00:00:00","-0001-01-01T00:00:00","+10000-01-01T00:00:00","+999999999-01-01T00:00:00")) {
                    mvc.perform(get("/api/reports/"+route).header("Authorization",basic)
                            .param("asOf","2027-01-01T12:00:00").param(parameter,date))
                            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
                }
            }
        }
    }

    @Test
    void reportWindowAcceptsSupportedYearBoundaries() {
        String absent="Year-range-"+UUID.randomUUID();
        assertEquals(0,reports.summary(absent,"0001-01-01T00:00:00","9999-12-31T23:59:59.999999").total());
        assertEquals(0,reports.backlog(absent,"0001-01-01T00:00:00","9999-12-31T23:59:59.999999").total());
    }

    @Test
    void serviceGroupsAreBoundedAndOrderedWithFilteredGroupTotals() {
        String name = "Group-" + UUID.randomUUID();
        String upper = name.toUpperCase(Locale.ROOT);
        var first = incidents.create(new CreateIncidentRequest("First", "Failure", IncidentSeverity.P2_HIGH, name));
        incidents.create(new CreateIncidentRequest("Second", "Failure", IncidentSeverity.P2_HIGH, name));
        incidents.create(new CreateIncidentRequest("Upper", "Failure", IncidentSeverity.P2_HIGH, upper));
        incidents.create(new CreateIncidentRequest("Excluded", "Failure", IncidentSeverity.P2_HIGH, name + "-other"));
        jdbc.update("update incidents set status='CLOSED',created_at=timestamp '2026-12-25 10:00:00',resolved_at=timestamp '2026-12-25 10:01:00' where id=?", first.id());
        var page = reports.services(name,null,null,0,1);
        assertEquals(2, page.totalElements());
        assertEquals(2, page.totalPages());
        assertEquals(name, page.content().getFirst().affectedService());
        assertEquals(2, page.content().getFirst().total());
        assertEquals(1, page.content().getFirst().resolvedCount());
        assertEquals(0, new java.math.BigDecimal("60").compareTo(page.content().getFirst().averageSeconds()));
        assertNull(reports.services(name,null,null,1,1).content().getFirst().averageSeconds());
        assertTrue(reports.services(name,null,null,2,1).content().isEmpty());
        incidents.create(new CreateIncidentRequest("Tie", "Failure", IncidentSeverity.P2_HIGH, upper));
        assertEquals(upper, reports.services(name,null,null,0,1).content().getFirst().affectedService());
        assertEquals(1, reports.services(name,"2026-12-25T10:00:00","2026-12-25T10:01:00",0,20).totalElements());
    }

    @Test
    void serviceGroupingRejectsUnboundedRequestsAndReturnsEmptyMetadata() {
        assertThrows(InvalidIncidentQueryException.class, () -> reports.services(null,null,null,-1,20));
        assertThrows(InvalidIncidentQueryException.class, () -> reports.services(null,null,null,0,101));
        assertThrows(InvalidIncidentQueryException.class, () -> reports.services(null,null,null,Integer.MAX_VALUE,100));
        var empty = reports.services("missing-"+UUID.randomUUID(),null,null,0,20);
        assertEquals(0, empty.totalElements());
        assertEquals(0, empty.totalPages());
        assertTrue(empty.content().isEmpty());
    }

    @Test
    void serviceGroupingUsesRealReadRoleSecurityAndPaginationErrors() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        mvc.perform(get("/api/reports/services")).andExpect(status().isUnauthorized());
        for (String credentials : List.of("viewer-test:test-viewer-only", "operator-test:test-operator-only")) {
            String basic = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/services").header("Authorization",basic).param("affectedService","missing-"+UUID.randomUUID()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.size").value(20));
            mvc.perform(get("/api/reports/services").header("Authorization",basic).param("size","101"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void creationWindowIsHalfOpenAndSharedBySummaryAndResolution() {
        String name = "Window-" + UUID.randomUUID();
        var ids = java.util.stream.IntStream.range(0, 3).mapToObj(n -> incidents.create(
                new CreateIncidentRequest("Window", "Failure", IncidentSeverity.P2_HIGH, name)).id()).toList();
        for (int n = 0; n < 3; n++) {
            var time = java.time.LocalDateTime.of(2026, 12, 25, 10 + n, 0);
            jdbc.update("update incidents set status='RESOLVED',created_at=?,resolved_at=? where id=?",time,time.plusMinutes(1),ids.get(n));
        }
        assertEquals(1, reports.summary(name,"2026-12-25T11:00:00","2026-12-25T12:00:00").total());
        assertEquals(1, reports.resolution(name,"2026-12-25T11:00:00","2026-12-25T12:00:00").resolvedCount());
        assertEquals(2, reports.summary(name,null,"2026-12-25T12:00:00").total());
        assertEquals(2, reports.summary(name,"2026-12-25T11:00:00",null).total());
        assertEquals(0, reports.summary(name,"2027-01-01T00:00:00",null).total());
    }

    @Test
    void rejectsInvalidDateWindowsThroughHttp() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        String basic = "Basic " + Base64.getEncoder().encodeToString("viewer-test:test-viewer-only".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (String route : List.of("summary", "resolution")) {
            for (String value : List.of("", "2026-12-25", "2026-12-25T10:00:00Z", "2026-02-30T10:00:00", "bad")) {
                mvc.perform(get("/api/reports/" + route).header("Authorization",basic).param("createdFrom",value))
                        .andExpect(status().isBadRequest());
            }
            mvc.perform(get("/api/reports/" + route).header("Authorization",basic)
                    .param("createdFrom","2026-12-25T12:00:00").param("createdBefore","2026-12-25T12:00:00"))
                    .andExpect(status().isBadRequest());
        }
    }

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
