package com.andrepereira.incidenthub.dto;

import com.andrepereira.incidenthub.domain.IncidentNote;
import java.time.LocalDateTime;

public record IncidentNoteResponse(Long id, String content, LocalDateTime createdAt, String author) {
    public static IncidentNoteResponse from(IncidentNote note) {
        return new IncidentNoteResponse(note.getId(), note.getContent(), note.getCreatedAt(), note.getAuthor());
    }
}
