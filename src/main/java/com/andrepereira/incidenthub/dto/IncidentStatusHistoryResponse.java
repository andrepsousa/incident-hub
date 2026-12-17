package com.andrepereira.incidenthub.dto;

import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.domain.IncidentStatusHistory;
import java.time.LocalDateTime;

public record IncidentStatusHistoryResponse(Long id, IncidentStatus fromStatus,
                                             IncidentStatus toStatus, LocalDateTime changedAt) {
    public static IncidentStatusHistoryResponse from(IncidentStatusHistory entry) {
        return new IncidentStatusHistoryResponse(entry.getId(), entry.getFromStatus(),
                entry.getToStatus(), entry.getChangedAt());
    }
}
