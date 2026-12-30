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
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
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

    @Test
    void orderedRowsAndAgesMatchLegacyNumericSqlAcrossThresholds() {
        String service="Equivalent-"+UUID.randomUUID();
        var random=new Random(30);
        for(int n=0;n<48;n++) {
            UUID id=fixture(service,IncidentSeverity.values()[n%4],
                    REF.minusSeconds(random.nextInt(90010)-5).plusNanos((n%3)*1000));
            jdbc.update("update incidents set status=? where id=?",IncidentStatus.values()[n%6].name(),id);
        }
        var from=REF.minusDays(2);
        var before=REF.plusSeconds(1);
        for(String severity:List.of("P1_CRITICAL","P3_MEDIUM")) {
            for(long minimum:new long[]{0,1,10,3600,86400,Long.MAX_VALUE}) {
                var expected=jdbc.query("select id,extract(epoch from (?::timestamp-created_at)) as age_seconds "
                                + "from incidents where status in ('OPEN','INVESTIGATING','IDENTIFIED','MONITORING') "
                                + "and lower(affected_service)=lower(?) and created_at >= ? and created_at < ? "
                                + "and severity=? and created_at <= ? "
                                + "and extract(epoch from (?::timestamp-created_at)) >= ? order by created_at,id limit ?",
                        (rs,index)->Map.entry(rs.getObject("id",UUID.class),rs.getBigDecimal("age_seconds")),
                        REF,service,from,before,severity,REF,REF,minimum,7);
                var actual=reports.oldestBacklog(AS_OF,service,from.toString(),before.toString(),7,severity,minimum).content();
                assertEquals(expected.stream().map(Map.Entry::getKey).toList(),actual.stream().map(i->i.id()).toList());
                for(int n=0;n<expected.size();n++) assertEquals(0,expected.get(n).getValue().compareTo(actual.get(n).ageSeconds()));
            }
        }
    }

    @Test
    void referenceYearBoundariesKeepMicrosecondsAndExtremeFallbackSafe() {
        // Keep the year-9999 fixture out of other tests' global newest-first queries.
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx -> {
            try {
                String service="Year-boundary-"+UUID.randomUUID();
                var start=LocalDateTime.of(1,1,1,0,0);
                UUID first=fixture(service,IncidentSeverity.P2_HIGH,start);
                var reference=start.plusSeconds(1).plusNanos(1000);
                var matching=reports.oldestBacklog(reference.toString(),service,null,null,20,null,1).content();
                assertEquals(List.of(first),matching.stream().map(i->i.id()).toList());
                assertEquals(0,new BigDecimal("1.000001").compareTo(matching.getFirst().ageSeconds()));
                // The cutoff for two seconds would cross into year zero; preserve numeric semantics.
                assertTrue(reports.oldestBacklog(reference.toString(),service,null,null,20,null,2).content().isEmpty());
                assertTrue(reports.oldestBacklog(reference.toString(),service,null,null,20,null,Long.MAX_VALUE).content().isEmpty());
                String lateService=service+"-late";
                var late=LocalDateTime.of(9999,12,31,23,59,59,999999000);
                UUID last=fixture(lateService,IncidentSeverity.P2_HIGH,late.minusSeconds(1));
                assertEquals(last,reports.oldestBacklog(late.toString(),lateService,null,null,1,null,1).content().getFirst().id());
            } finally {
                tx.setRollbackOnly();
            }
        });
    }

    private UUID fixture(String service,IncidentSeverity severity,LocalDateTime created) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into incidents(id,code,title,description,severity,status,affected_service,created_at,updated_at) "
                        + "values (?,?,'Focused triage','Failure',?,'OPEN',?,?,?)",
                id,"FOC-"+UUID.randomUUID().toString().substring(0,20),severity.name(),service,created,created);
        return id;
    }
}
