package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.dto.*;
import com.andrepereira.incidenthub.exception.IncidentNotFoundException;
import com.andrepereira.incidenthub.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentNotePersistenceTest {
    @Autowired IncidentService incidents;
    @Autowired IncidentNoteService notes;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    private IncidentResponse incident() {
        return incidents.create(new CreateIncidentRequest("Investigation " + UUID.randomUUID(),
                "Queue stopped", IncidentSeverity.P2_HIGH, "QueueHandler"));
    }

    @Test
    void returnsUnknownLegacyAuthorAlongsideNewAuthenticatedAuthor() {
        var incident = incident();
        jdbc.update("insert into incident_notes (incident_id, content, created_at) values (?, ?, timestamp '2026-12-20 09:00:00')",
                incident.id(), "Legacy observation");
        var fresh = notes.create(incident.code(), new CreateIncidentNoteRequest("New observation"), "Andre");
        var page = notes.findAll(incident.code(), 0, 20);
        assertEquals(2, page.totalElements());
        assertNull(page.content().getFirst().author());
        assertEquals("Legacy observation", page.content().getFirst().content());
        assertEquals("Andre", page.content().getLast().author());
        assertEquals(fresh.id(), page.content().getLast().id());
    }

    @Test
    void paginatesOnlyIncidentNotesWithIdTieBreaker() {
        var first = incident();
        var other = incident();
        assertEquals(0, notes.findAll(first.code(), 0, 2).totalElements());
        var one = notes.create(first.code(), new CreateIncidentNoteRequest("First observation"), "operator-test");
        notes.create(other.code(), new CreateIncidentNoteRequest("Other incident"), "operator-test");
        var two = notes.create(first.code(), new CreateIncidentNoteRequest("Second observation"), "operator-test");
        var three = notes.create(first.code(), new CreateIncidentNoteRequest("Third observation"), "operator-test");
        jdbc.update("update incident_notes set created_at = timestamp '2026-12-18 10:00:00' where incident_id = ?", first.id());
        var page = notes.findAll(first.code(), 0, 2);
        assertEquals(3, page.totalElements());
        assertEquals(2, page.totalPages());
        assertEquals(java.util.List.of(one.id(), two.id()), page.content().stream().map(IncidentNoteResponse::id).toList());
        assertEquals(three.id(), notes.findAll(first.code(), 1, 2).content().getFirst().id());
        assertTrue(notes.findAll(first.code(), 2, 2).content().isEmpty());
        assertEquals(3, notes.findAll(first.code(), 2, 2).totalElements());
        assertEquals(1, notes.findAll(other.code(), 0, 2).totalElements());
        // Dates are the primary sort key; IDs only break ties.
        jdbc.update("update incident_notes set created_at = timestamp '2026-12-17 10:00:00' where id = ?", three.id());
        assertEquals(three.id(), notes.findAll(first.code(), 0, 2).content().getFirst().id());
        assertThrows(IncidentNotFoundException.class, () -> notes.findAll("missing-" + UUID.randomUUID(), 0, 20));
    }

    @Test
    void appendsNotesAfterClosureWithoutChangingResolution() {
        var created = incident();
        for (var status : new IncidentStatus[]{
                IncidentStatus.INVESTIGATING,
                IncidentStatus.IDENTIFIED,
                IncidentStatus.MONITORING,
                IncidentStatus.RESOLVED,
                IncidentStatus.CLOSED}) {
            incidents.updateStatus(created.code(), new UpdateIncidentStatusRequest(status));
        }
        var closed = incidents.findByCode(created.code());
        var history = incidents.findStatusHistory(created.code());
        notes.create(created.code(), new CreateIncidentNoteRequest("Post-incident observation"), "operator-test");
        assertEquals(closed, incidents.findByCode(created.code()));
        assertEquals(history, incidents.findStatusHistory(created.code()));
        assertEquals("Post-incident observation", notes.findAll(created.code(), 0, 20).content().getFirst().content());
    }

    @Test
    void persistsNoteAndPreservesIncidentState() {
        var incident = incident();
        var before = incidents.findByCode(incident.code());
        var note = notes.create(incident.code(), new CreateIncidentNoteRequest("  Reinício não resolveu.  "), "operator-test");
        assertNotNull(note.id());
        assertEquals("operator-test", note.author());
        assertEquals("operator-test", jdbc.queryForObject("select author from incident_notes where id = ?", String.class, note.id()));
        assertNotNull(note.createdAt());
        assertEquals("Reinício não resolveu.", note.content());
        assertEquals(note.content(), jdbc.queryForObject("select content from incident_notes where id = ?", String.class, note.id()));
        assertEquals(incident.id(), jdbc.queryForObject("select incident_id from incident_notes where id = ?", UUID.class, note.id()));
        assertEquals(before, incidents.findByCode(incident.code()));
        assertTrue(incidents.findStatusHistory(incident.code()).isEmpty());
    }

    @Test
    void rollsBackNoteWithOuterTransaction() {
        var incident = incident();
        var transaction = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            notes.create(incident.code(), new CreateIncidentNoteRequest("Investigating logs"), "operator-test");
            throw new IllegalStateException("Simulated failure");
        }));
        assertEquals(0, jdbc.queryForObject("select count(*) from incident_notes where incident_id = ?", Integer.class, incident.id()));
    }

    @Test
    void missingIncidentCannotReceiveNotes() {
        assertThrows(IncidentNotFoundException.class, () -> notes.create("missing-" + UUID.randomUUID(),
                new CreateIncidentNoteRequest("Investigating logs"), "operator-test"));
    }
}
