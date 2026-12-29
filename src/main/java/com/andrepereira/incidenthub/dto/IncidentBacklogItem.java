package com.andrepereira.incidenthub.dto;

import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record IncidentBacklogItem(UUID id, String code, String title, IncidentSeverity severity,
                                  IncidentStatus status, String affectedService,
                                  LocalDateTime createdAt, BigDecimal ageSeconds) {}
