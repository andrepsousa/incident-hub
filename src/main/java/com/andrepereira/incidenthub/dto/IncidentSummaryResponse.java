package com.andrepereira.incidenthub.dto;

import com.andrepereira.incidenthub.domain.*;
import java.util.Map;

public record IncidentSummaryResponse(long total, Map<IncidentStatus, Long> byStatus,
                                      Map<IncidentSeverity, Long> bySeverity) {}
