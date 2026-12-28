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
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentBacklogAgeTest {
    @Autowired IncidentReportService reports;
    @Autowired IncidentService incidents;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext context;

    @Test
    void ageUsesExplicitReferenceCurrentStatesAndMicrosecondBoundaries() {
        String service = "Age-" + UUID.randomUUID();
        var reference = LocalDateTime.parse("2026-12-28T12:00:00.500000");
        long[] nanos = {0,10_000_000_000L,60_500_000_000L,100_000_000_000L};
        int index=0;
        for (var state : IncidentStatus.values()) {
            fixture(service,state,reference.minusNanos(nanos[index++ % 4]));
        }
        fixture(service,IncidentStatus.OPEN,reference.plusNanos(1000));
        fixture(service+"-other",IncidentStatus.OPEN,reference.minusDays(10));
        var before = jdbc.queryForList("select * from incidents where affected_service=? order by code",service);
        var result = reports.backlogAge(reference.toString(),"  "+service.toUpperCase(Locale.ROOT)+"  ",null,null);
        assertEquals(reference,result.asOf());
        assertEquals(4,result.eligibleCount());
        decimal("42.625",result.averageSeconds());
        decimal("0",result.minimumSeconds());
        decimal("100",result.maximumSeconds());
        assertEquals(5,reports.backlog(service,null,null).total());
        assertEquals(before,jdbc.queryForList("select * from incidents where affected_service=? order by code",service));
    }

    @Test
    void creationWindowIsHalfOpenAndReferenceCanMoveWithoutChangingRows() {
        String service = "Age-window-"+UUID.randomUUID();
        for (int hour=10;hour<=13;hour++) fixture(service,IncidentStatus.OPEN,LocalDateTime.of(2026,12,28,hour,0));
        var selected = reports.backlogAge("2026-12-28T12:00:00",service,"2026-12-28T11:00:00","2026-12-28T12:00:00");
        assertEquals(1,selected.eligibleCount());
        decimal("3600",selected.averageSeconds());
        assertEquals(3,reports.backlogAge("2026-12-28T12:00:00",service,null,null).eligibleCount());
        assertEquals(4,reports.backlogAge("2026-12-28T13:00:00",service,null,null).eligibleCount());
    }

    @Test
    void emptyOrFutureOnlySampleHasNullAges() {
        String service = "Age-empty-"+UUID.randomUUID();
        fixture(service,IncidentStatus.OPEN,LocalDateTime.of(2026,12,28,13,0));
        for (String name : List.of(service,service+"-missing")) {
            var result = reports.backlogAge("2026-12-28T12:00:00",name,null,null);
            assertEquals(0,result.eligibleCount());
            assertNull(result.averageSeconds());
            assertNull(result.minimumSeconds());
            assertNull(result.maximumSeconds());
        }
    }

    @Test
    void ageRequiresAuthenticationReferenceAndValidFiltersForBothReadRoles() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
        mvc.perform(get("/api/reports/backlog-age")).andExpect(status().isUnauthorized());
        for (String credentials : List.of("viewer-test:test-viewer-only","operator-test:test-operator-only")) {
            String basic="Basic "+Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/backlog-age").header("Authorization",basic))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
            for (String value : List.of("", "bad", "2026-12-28", "2026-12-28T12:00:00Z", "2026-02-30T12:00:00",
                    "2026-12-28T12:00:00.000000001","0000-01-01T00:00:00","+10000-01-01T00:00:00")) {
                mvc.perform(get("/api/reports/backlog-age").header("Authorization",basic).param("asOf",value))
                        .andExpect(status().isBadRequest());
            }
            mvc.perform(get("/api/reports/backlog-age").header("Authorization",basic)
                    .param("asOf","2026-12-28T12:00:00").param("affectedService","missing-"+UUID.randomUUID()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.eligibleCount").value(0))
                    .andExpect(jsonPath("$.asOf").value("2026-12-28T12:00:00"));
            mvc.perform(get("/api/reports/backlog-age").header("Authorization",basic)
                    .param("asOf","2026-12-28T12:00:00").param("affectedService"," "))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/reports/backlog-age").header("Authorization",basic)
                    .param("asOf","2026-12-28T12:00:00").param("createdFrom","bad"))
                    .andExpect(status().isBadRequest());
        }
    }

    private void fixture(String service, IncidentStatus state, LocalDateTime createdAt) {
        var incident=incidents.create(new CreateIncidentRequest("Age", "Failure", IncidentSeverity.P2_HIGH,service));
        jdbc.update("update incidents set status=?,created_at=?,resolved_at=timestamp '2026-12-28 12:00:00' where id=?",
                state.name(),createdAt,incident.id());
    }

    private void decimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0,new BigDecimal(expected).compareTo(actual));
    }
}
