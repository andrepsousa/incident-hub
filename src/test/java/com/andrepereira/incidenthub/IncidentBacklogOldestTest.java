package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.service.IncidentReportService;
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
class IncidentBacklogOldestTest {
    @Autowired IncidentReportService reports;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext context;
    private static final String AS_OF="2026-12-29T12:00:00.500000";
    private static final LocalDateTime REF=LocalDateTime.parse(AS_OF);

    @Test
    void oldestUsesCurrentStatesStableTieBreakAndNonnegativeAgesWithoutChangingRows() {
        String service="Oldest-"+UUID.randomUUID();
        UUID first=UUID.fromString("12345678-1234-1234-1234-000000000001");
        UUID second=UUID.fromString("12345678-1234-1234-1234-000000000002");
        UUID oldest=UUID.randomUUID();
        fixture(second,service,IncidentStatus.INVESTIGATING,REF.minusNanos(60_500_000_000L));
        fixture(first,service,IncidentStatus.OPEN,REF.minusNanos(60_500_000_000L));
        fixture(oldest,service,IncidentStatus.IDENTIFIED,REF.minusSeconds(100));
        UUID zero=fixture(UUID.randomUUID(),service,IncidentStatus.MONITORING,REF);
        fixture(UUID.randomUUID(),service,IncidentStatus.RESOLVED,REF.minusDays(2));
        fixture(UUID.randomUUID(),service,IncidentStatus.CLOSED,REF.minusDays(2));
        fixture(UUID.randomUUID(),service,IncidentStatus.OPEN,REF.plusNanos(1000));
        fixture(UUID.randomUUID(),service+"-other",IncidentStatus.OPEN,REF.minusDays(3));
        var before=jdbc.queryForList("select * from incidents where affected_service=? order by code",service);
        var result=reports.oldestBacklog(AS_OF,"  "+service.toUpperCase(Locale.ROOT)+"  ",null,null,100);
        assertEquals(REF,result.asOf());
        assertEquals(List.of(oldest,first,second,zero),result.content().stream().map(i->i.id()).toList());
        assertEquals(0,new BigDecimal("60.5").compareTo(result.content().get(1).ageSeconds()));
        assertEquals(0,BigDecimal.ZERO.compareTo(result.content().getLast().ageSeconds()));
        assertEquals("Triage title",result.content().getFirst().title());
        assertEquals(IncidentSeverity.P2_HIGH,result.content().getFirst().severity());
        assertEquals(List.of(oldest,first),reports.oldestBacklog(AS_OF,service,null,null,2).content().stream().map(i->i.id()).toList());
        assertEquals(before,jdbc.queryForList("select * from incidents where affected_service=? order by code",service));
    }

    @Test
    void creationWindowAndMissingServiceAreAppliedBeforeLimit() {
        String service="Oldest-window-"+UUID.randomUUID();
        for (int hour=9;hour<=12;hour++) fixture(UUID.randomUUID(),service,IncidentStatus.OPEN,LocalDateTime.of(2026,12,29,hour,0));
        var result=reports.oldestBacklog(AS_OF,service,"2026-12-29T10:00:00","2026-12-29T11:00:00",1);
        assertEquals(1,result.content().size());
        assertEquals(LocalDateTime.of(2026,12,29,10,0),result.content().getFirst().createdAt());
        assertTrue(reports.oldestBacklog(AS_OF,service+"-missing",null,null,20).content().isEmpty());
    }

    @Test
    void maximumLimitReallyBoundsReturnedRows() {
        String service="Oldest-bound-"+UUID.randomUUID();
        for (int n=0;n<101;n++) fixture(UUID.randomUUID(),service,IncidentStatus.OPEN,REF.minusSeconds(n));
        assertEquals(100,reports.oldestBacklog(AS_OF,service,null,null,100).content().size());
        assertEquals(20,reports.oldestBacklog(AS_OF,service,null,null,20).content().size());
    }

    @Test
    void oldestUsesRealReadRoleSecurityAndJsonValidationErrors() throws Exception {
        var mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
        mvc.perform(get("/api/reports/backlog-oldest")).andExpect(status().isUnauthorized());
        String service="Oldest-http-"+UUID.randomUUID();
        UUID id=fixture(UUID.randomUUID(),service,IncidentStatus.OPEN,REF.minusSeconds(1));
        for (String credentials:List.of("viewer-test:test-viewer-only","operator-test:test-operator-only")) {
            String basic="Basic "+Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("affectedService",service))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.limit").value(20))
                    .andExpect(jsonPath("$.content[0].id").value(id.toString())).andExpect(jsonPath("$.content[0].ageSeconds").value(1));
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
            for(String limit:List.of("0","-1","101","bad")) {
                mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("limit",limit))
                        .andExpect(status().isBadRequest());
            }
            for(String value:List.of("", "bad", "2026-12-29T12:00:00Z", "2026-12-29T12:00:00.000000001")) {
                mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",value))
                        .andExpect(status().isBadRequest());
            }
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("affectedService"," "))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("createdFrom","bad"))
                    .andExpect(status().isBadRequest());
        }
    }

    private UUID fixture(UUID id,String service,IncidentStatus status,LocalDateTime created) {
        jdbc.update("insert into incidents(id,code,title,description,severity,status,affected_service,created_at,updated_at,resolved_at) "
                        + "values (?,?,'Triage title','Failure','P2_HIGH',?,?,?, ?,timestamp '2026-12-29 12:00:00')",
                id,"TRG-"+UUID.randomUUID().toString().substring(0,20),status.name(),service,created,created);
        return id;
    }
}
