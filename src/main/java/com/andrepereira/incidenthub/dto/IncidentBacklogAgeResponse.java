package com.andrepereira.incidenthub.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record IncidentBacklogAgeResponse(LocalDateTime asOf, long eligibleCount,
                                         BigDecimal averageSeconds, BigDecimal minimumSeconds,
                                         BigDecimal maximumSeconds) {}
