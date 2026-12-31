package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.dto.IncidentBacklogItem;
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
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentTriageCursorTest {
    @Autowired IncidentReportService reports;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext context;
    private static final String AS_OF="2026-12-31T12:00:00.123456";
    private static final LocalDateTime REF=LocalDateTime.parse(AS_OF);

    @Test
    void traversesMoreThanOneHundredTiedRowsInNativeUuidOrderWithoutDuplicates() {
        String service="Cursor-ties-"+UUID.randomUUID();
        for(int n=0;n<205;n++) fixture(service,REF.minusSeconds(60),IncidentSeverity.P2_HIGH);
        var expected=jdbc.queryForList("select id from incidents where affected_service=? order by created_at,id",UUID.class,service);
        var collected=new ArrayList<UUID>();
        String afterTime=null,afterId=null;
        for(int size:List.of(100,100,5)) {
            var page=reports.oldestBacklog(AS_OF,service,null,null,100,null,0,afterTime,afterId);
            assertEquals(size,page.content().size());
            collected.addAll(page.content().stream().map(IncidentBacklogItem::id).toList());
            var last=page.content().getLast();
            afterTime=last.createdAt().toString();
            afterId=last.id().toString();
        }
        assertEquals(expected,collected);
        assertEquals(205,new HashSet<>(collected).size());
        assertTrue(reports.oldestBacklog(AS_OF,service,null,null,100,null,0,afterTime,afterId).content().isEmpty());
    }

    @Test
    void continuationSurvivesResolvedBoundaryAndEarlierInsertion() {
        String service="Cursor-changing-"+UUID.randomUUID();
        var ids=new ArrayList<UUID>();
        for(int seconds=5;seconds>=1;seconds--) ids.add(fixture(service,REF.minusSeconds(seconds),IncidentSeverity.P2_HIGH));
        var first=reports.oldestBacklog(AS_OF,service,null,null,2);
        var boundary=first.content().getLast();
        jdbc.update("update incidents set status='RESOLVED' where id=?",boundary.id());
        fixture(service,REF.minusSeconds(6),IncidentSeverity.P2_HIGH);
        var next=reports.oldestBacklog(AS_OF,service,null,null,100,null,0,
                boundary.createdAt().toString(),boundary.id().toString());
        assertEquals(ids.subList(2,5),next.content().stream().map(IncidentBacklogItem::id).toList());
    }

    @Test
    void cursorCombinesWithAllFiltersAndNeedNotReferenceAnExistingRow() {
        String service="Cursor-filters-"+UUID.randomUUID();
        fixture(service,REF.minusSeconds(100),IncidentSeverity.P1_CRITICAL);
        UUID first=fixture(service,REF.minusSeconds(80),IncidentSeverity.P1_CRITICAL);
        fixture(service,REF.minusSeconds(70),IncidentSeverity.P2_HIGH);
        UUID second=fixture(service,REF.minusSeconds(60),IncidentSeverity.P1_CRITICAL);
        fixture(service,REF.minusSeconds(50),IncidentSeverity.P1_CRITICAL);
        fixture(service+"-other",REF.minusSeconds(65),IncidentSeverity.P1_CRITICAL);
        var page=reports.oldestBacklog(AS_OF," "+service.toUpperCase(Locale.ROOT)+" ",
                REF.minusSeconds(90).toString(),REF.toString(),1,"P1_CRITICAL",60,null,null);
        assertEquals(first,page.content().getFirst().id());
        var boundary=page.content().getLast();
        var next=reports.oldestBacklog(AS_OF,service,REF.minusSeconds(90).toString(),REF.toString(),1,"P1_CRITICAL",60,
                boundary.createdAt().toString(),boundary.id().toString());
        assertEquals(second,next.content().getFirst().id());
        assertTrue(reports.oldestBacklog(AS_OF,service,null,null,20,null,0,
                REF.plusSeconds(1).toString(),UUID.randomUUID().toString()).content().isEmpty());
    }

    @Test
    void cursorUsesRealReadRolesAndRejectsPartialOrMalformedPositions() throws Exception {
        var mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
        String id=UUID.randomUUID().toString();
        mvc.perform(get("/api/reports/backlog-oldest").param("asOf",AS_OF).param("afterCreatedAt",AS_OF).param("afterId",id))
                .andExpect(status().isUnauthorized());
        for(String credentials:List.of("viewer-test:test-viewer-only","operator-test:test-operator-only")) {
            String basic="Basic "+Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("afterCreatedAt",AS_OF))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF).param("afterId",id))
                    .andExpect(status().isBadRequest());
            for(String value:List.of("", "bad", "2026-12-31T12:00:00Z", "2026-12-31T12:00:00.000000001")) {
                mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF)
                        .param("afterCreatedAt",value).param("afterId",id)).andExpect(status().isBadRequest());
            }
            for(String value:List.of("", "bad", "1-1-1-1-1")) {
                mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF)
                        .param("afterCreatedAt",AS_OF).param("afterId",value)).andExpect(status().isBadRequest());
            }
            mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF)
                    .param("affectedService","missing-"+UUID.randomUUID()).param("afterCreatedAt",AS_OF).param("afterId",id.toUpperCase(Locale.ROOT)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        }
    }

    @Test
    void continuationMetadataUsesLastReturnedItemAndDetectsExactEnd() {
        String service="Cursor-next-"+UUID.randomUUID();
        var ids=new ArrayList<UUID>();
        for(int age=3;age>=1;age--) ids.add(fixture(service,REF.minusSeconds(age),IncidentSeverity.P2_HIGH));
        var first=reports.oldestBacklog(AS_OF,service,null,null,2);
        assertTrue(first.hasMore());
        assertEquals(ids.subList(0,2),first.content().stream().map(IncidentBacklogItem::id).toList());
        assertEquals(ids.get(1),first.nextAfterId());
        assertEquals(first.content().getLast().createdAt(),first.nextAfterCreatedAt());
        var last=reports.oldestBacklog(AS_OF,service,null,null,2,null,0,
                first.nextAfterCreatedAt().toString(),first.nextAfterId().toString());
        assertEquals(List.of(ids.get(2)),last.content().stream().map(IncidentBacklogItem::id).toList());
        assertFalse(last.hasMore());
        assertNull(last.nextAfterCreatedAt());
        assertNull(last.nextAfterId());
        var exact=reports.oldestBacklog(AS_OF,service,null,null,3);
        assertEquals(3,exact.content().size());
        assertFalse(exact.hasMore());
        assertNull(exact.nextAfterId());
        var empty=reports.oldestBacklog(AS_OF,service+"-missing",null,null,20);
        assertTrue(empty.content().isEmpty());
        assertFalse(empty.hasMore());
        assertNull(empty.nextAfterCreatedAt());
        assertNull(empty.nextAfterId());
    }

    @Test
    void lookaheadNeverLeaksExtraItemAndRespectsFiltersAtMaximumLimit() {
        String service="Cursor-lookahead-"+UUID.randomUUID();
        for(int n=0;n<101;n++) fixture(service,REF.minusSeconds(60),IncidentSeverity.P1_CRITICAL);
        fixture(service,REF.minusSeconds(120),IncidentSeverity.P2_HIGH);
        var first=reports.oldestBacklog(AS_OF,service,REF.minusSeconds(90).toString(),null,100,"P1_CRITICAL",60,null,null);
        assertEquals(100,first.content().size());
        assertTrue(first.hasMore());
        assertEquals(first.content().getLast().id(),first.nextAfterId());
        var last=reports.oldestBacklog(AS_OF,service,REF.minusSeconds(90).toString(),null,100,"P1_CRITICAL",60,
                first.nextAfterCreatedAt().toString(),first.nextAfterId().toString());
        assertEquals(1,last.content().size());
        assertFalse(last.hasMore());
        assertFalse(first.content().stream().map(IncidentBacklogItem::id).toList().contains(last.content().getFirst().id()));
        String filtered=service+"-filtered";
        fixture(filtered,REF.minusSeconds(60),IncidentSeverity.P1_CRITICAL);
        fixture(filtered,REF.minusSeconds(120),IncidentSeverity.P2_HIGH);
        assertFalse(reports.oldestBacklog(AS_OF,filtered,null,null,1,"P1_CRITICAL",0).hasMore());
    }

    @Test
    void httpClientsCanFollowReturnedPositionAndReceiveExplicitNullAtEnd() throws Exception {
        var mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
        String service="Cursor-roundtrip-"+UUID.randomUUID();
        for(int age=3;age>=1;age--) fixture(service,REF.minusSeconds(age),IncidentSeverity.P2_HIGH);
        var json=tools.jackson.databind.json.JsonMapper.builder().build();
        for(String credentials:List.of("viewer-test:test-viewer-only","operator-test:test-operator-only")) {
            String basic="Basic "+Base64.getEncoder().encodeToString(credentials.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var first=mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF)
                            .param("affectedService",service).param("limit","2"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(true))
                    .andExpect(jsonPath("$.content.length()").value(2)).andReturn();
            var body=json.readTree(first.getResponse().getContentAsString());
            assertEquals(body.path("content").get(1).path("id").asString(),body.path("nextAfterId").asString());
            var last=mvc.perform(get("/api/reports/backlog-oldest").header("Authorization",basic).param("asOf",AS_OF)
                            .param("affectedService",service).param("limit","2")
                            .param("afterCreatedAt",body.path("nextAfterCreatedAt").asString()).param("afterId",body.path("nextAfterId").asString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(false))
                    .andExpect(jsonPath("$.content.length()").value(1)).andReturn();
            var tail=json.readTree(last.getResponse().getContentAsString());
            assertTrue(tail.path("nextAfterCreatedAt").isNull());
            assertTrue(tail.path("nextAfterId").isNull());
        }
    }

    private UUID fixture(String service,LocalDateTime created,IncidentSeverity severity) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into incidents(id,code,title,description,severity,status,affected_service,created_at,updated_at) "
                        + "values (?,?,'Cursor triage','Failure',?,'OPEN',?,?,?)",
                id,"CUR-"+UUID.randomUUID().toString().substring(0,20),severity.name(),service,created,created);
        return id;
    }
}
