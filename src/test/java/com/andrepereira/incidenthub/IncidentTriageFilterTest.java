package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.exception.InvalidIncidentQueryException;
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
class IncidentTriageFilterTest {
    @Autowired IncidentReportService reports;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext context;
    private static final String AS_OF="2026-12-29T12:00:00.500000";
    private static final LocalDateTime REF=LocalDateTime.parse(AS_OF);

    @Test
    void severityAndInclusiveAgeApplyBeforeLimitWithoutRoundingFractions() {
        String service="Focused-"+UUID.randomUUID();
        fixture(service,IncidentSeverity.P4_LOW,REF.minusSeconds(1000));
        fixture(service,IncidentSeverity.P1_CRITICAL,REF.minusSeconds(1000));
        fixture(service,IncidentSeverity.P1_CRITICAL,REF.minusSeconds(10).plusNanos(1000));
        UUID equal=fixture(service,IncidentSeverity.P1_CRITICAL,REF.minusSeconds(10));
        UUID older=fixture(service,IncidentSeverity.P1_CRITICAL,REF.minusSeconds(10).minusNanos(1000));
        var before=jdbc.queryForList("select * from incidents where affected_service=? order by code",service);
        var result=reports.oldestBacklog(AS_OF,"  "+service.toUpperCase(Locale.ROOT)+"  ",
                REF.minusSeconds(20).toString(),REF.toString(),2,"P1_CRITICAL",10);
        assertEquals(List.of(older,equal),result.content().stream().map(i->i.id()).toList());
        assertEquals(0,new BigDecimal("10.000001").compareTo(result.content().getFirst().ageSeconds()));
        assertEquals(0,BigDecimal.TEN.compareTo(result.content().getLast().ageSeconds()));
        assertEquals(older,reports.oldestBacklog(AS_OF,service,REF.minusSeconds(20).toString(),null,1,"P1_CRITICAL",10)
                .content().getFirst().id());
        assertEquals(before,jdbc.queryForList("select * from incidents where affected_service=? order by code",service));
    }

    @Test
    void defaultThresholdPreservesZeroAgeAndHugeThresholdDoesNotOverflowTimestamp() {
        String service="Threshold-"+UUID.randomUUID();
        fixture(service,IncidentSeverity.P2_HIGH,REF);
        fixture(service,IncidentSeverity.P2_HIGH,REF.minusSeconds(1));
        assertEquals(reports.oldestBacklog(AS_OF,service,null,null,20).content(),
                reports.oldestBacklog(AS_OF,service,null,null,20,null,0).content());
        assertEquals(2,reports.oldestBacklog(AS_OF,service,null,null,20,null,0).content().size());
        assertTrue(reports.oldestBacklog(AS_OF,service,null,null,20,null,Long.MAX_VALUE).content().isEmpty());
        assertThrows(InvalidIncidentQueryException.class,()->reports.oldestBacklog(AS_OF,service,null,null,20,null,-1));
    }

    @Test
    void focusedFiltersUseBothReadRolesAndRejectInvalidHttpValues() throws Exception {
        var mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
        String service="Focused-http-"+UUID.randomUUID();
        UUID id=fixture(service,IncidentSeverity.P1_CRITICAL,REF.minusSeconds(120));
        fixture(service,IncidentSeverity.P2_HIGH,REF.minusSeconds(240));
        for(String credentials:List.of("viewer-test:test-viewer-only","operator-test:test-operator-only")) {
            String basic="Basic "+Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF)
                    .param("affectedService",service).param("severity","P1_CRITICAL").param("minAgeSeconds","120").param("limit","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(id.toString()))
                    .andExpect(jsonPath("$.content[0].ageSeconds").value(120));
            for(String severity:List.of("","UNKNOWN","p1_critical"," P1_CRITICAL ")) {
                mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("severity",severity))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
            }
            for(String age:List.of("-1","bad","0.5","9223372036854775808")) {
                mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("minAgeSeconds",age))
                        .andExpect(status().isBadRequest());
            }
        }
    }

    private UUID fixture(String service,IncidentSeverity severity,LocalDateTime created) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into incidents(id,code,title,description,severity,status,affected_service,created_at,updated_at) "
                        + "values (?,?,'Focused triage','Failure',?,'OPEN',?,?,?)",
                id,"FOC-"+UUID.randomUUID().toString().substring(0,20),severity.name(),service,created,created);
        return id;
    }
}
