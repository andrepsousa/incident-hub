package com.andrepereira.incidenthub.dto;

import java.math.BigDecimal;

public record IncidentResolutionResponse(long resolvedCount, BigDecimal averageSeconds,
                                         BigDecimal minimumSeconds, BigDecimal maximumSeconds) {}
