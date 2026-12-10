package com.andrepereira.incidenthub.dto;

import com.andrepereira.incidenthub.domain.IncidentStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateIncidentStatusRequest(@NotNull IncidentStatus status) {
}
