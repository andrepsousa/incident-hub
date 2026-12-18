package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.IncidentSeverity;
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
    void persistsNoteAndPreservesIncidentState() {
        var incident = incident();
        var before = incidents.findByCode(incident.code());
        var note = notes.create(incident.code(), new CreateIncidentNoteRequest("  Reinício não resolveu.  "));
        assertNotNull(note.id());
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
            notes.create(incident.code(), new CreateIncidentNoteRequest("Investigating logs"));
            throw new IllegalStateException("Simulated failure");
        }));
        assertEquals(0, jdbc.queryForObject("select count(*) from incident_notes where incident_id = ?", Integer.class, incident.id()));
    }

    @Test
    void missingIncidentCannotReceiveNotes() {
        assertThrows(IncidentNotFoundException.class, () -> notes.create("missing-" + UUID.randomUUID(),
                new CreateIncidentNoteRequest("Investigating logs")));
    }
}
