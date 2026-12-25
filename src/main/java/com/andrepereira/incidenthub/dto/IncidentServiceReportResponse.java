package com.andrepereira.incidenthub.dto;
import java.math.BigDecimal;
public record IncidentServiceReportResponse(String affectedService, long total,
                                            long resolvedCount, BigDecimal averageSeconds) {}
