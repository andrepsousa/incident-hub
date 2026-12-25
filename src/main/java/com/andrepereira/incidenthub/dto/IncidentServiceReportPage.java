package com.andrepereira.incidenthub.dto;
import java.util.List;
public record IncidentServiceReportPage(List<IncidentServiceReportResponse> content, int page, int size,
                                        long totalElements, long totalPages) {}
