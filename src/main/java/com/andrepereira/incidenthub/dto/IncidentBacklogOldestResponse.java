package com.andrepereira.incidenthub.dto;

import java.time.LocalDateTime;
import java.util.List;

public record IncidentBacklogOldestResponse(LocalDateTime asOf, int limit,
                                            List<IncidentBacklogItem> content) {}
