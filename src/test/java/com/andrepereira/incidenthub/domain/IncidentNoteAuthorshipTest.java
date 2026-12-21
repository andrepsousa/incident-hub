package com.andrepereira.incidenthub.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IncidentNoteAuthorshipTest {
    private Incident incident() {
        return new Incident("INC-2026-00001", "Queue stopped", "Failure", IncidentSeverity.P2_HIGH, "QueueHandler");
    }

    @Test
    void newNotesRequireNonblankBoundedAuthor() {
        assertThrows(IllegalArgumentException.class, () -> new IncidentNote(incident(), "Logs checked", null));
        for (var author : new String[]{"", " ", "x".repeat(101)}) {
            assertThrows(IllegalArgumentException.class, () -> new IncidentNote(incident(), "Logs checked", author));
        }
    }

    @Test
    void keepsTheAuthenticatedAccountSnapshotExactly() {
        var note = new IncidentNote(incident(), "  Logs checked  ", "Andre");
        assertEquals("Andre", note.getAuthor());
        assertEquals("Logs checked", note.getContent());
    }
}
