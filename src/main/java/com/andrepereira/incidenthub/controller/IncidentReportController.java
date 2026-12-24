package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.dto.IncidentSummaryResponse;
import com.andrepereira.incidenthub.dto.IncidentResolutionResponse;
import com.andrepereira.incidenthub.service.IncidentReportService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
public class IncidentReportController {
    private final IncidentReportService service;
    public IncidentReportController(IncidentReportService service) { this.service = service; }
    @GetMapping("/summary")
    public IncidentSummaryResponse summary(@RequestParam(required = false) String affectedService) {
        return service.summary(affectedService);
    }
    @GetMapping("/resolution")
    public IncidentResolutionResponse resolution(@RequestParam(required = false) String affectedService) {
        return service.resolution(affectedService);
    }
}
