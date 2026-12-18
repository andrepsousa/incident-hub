package com.andrepereira.incidenthub.dto;

import org.springframework.data.domain.Page;
import java.util.List;

public record IncidentNotePageResponse(List<IncidentNoteResponse> content, int page, int size,
                                       long totalElements, int totalPages) {
    public static IncidentNotePageResponse from(Page<IncidentNoteResponse> result) {
        return new IncidentNotePageResponse(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
