package com.andrepereira.incidenthub.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record IncidentBacklogOldestResponse(LocalDateTime asOf, int limit,
                                            List<IncidentBacklogItem> content, boolean hasMore,
                                            LocalDateTime nextAfterCreatedAt, UUID nextAfterId) {}
