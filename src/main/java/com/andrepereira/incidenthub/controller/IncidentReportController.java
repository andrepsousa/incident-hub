package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.dto.IncidentSummaryResponse;
import com.andrepereira.incidenthub.dto.IncidentBacklogAgeResponse;
import com.andrepereira.incidenthub.dto.IncidentBacklogOldestResponse;
import com.andrepereira.incidenthub.dto.IncidentServiceReportPage;
import com.andrepereira.incidenthub.dto.IncidentResolutionResponse;
import com.andrepereira.incidenthub.service.IncidentReportService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
public class IncidentReportController {
    private final IncidentReportService service;
    public IncidentReportController(IncidentReportService service) { this.service = service; }
    @GetMapping("/summary")
    public IncidentSummaryResponse summary(@RequestParam(required = false) String affectedService,
            @RequestParam(required = false) String createdFrom, @RequestParam(required = false) String createdBefore) {
        return service.summary(affectedService, createdFrom, createdBefore);
    }
    @GetMapping("/backlog")
    public IncidentSummaryResponse backlog(@RequestParam(required = false) String affectedService,
            @RequestParam(required = false) String createdFrom, @RequestParam(required = false) String createdBefore) {
        return service.backlog(affectedService, createdFrom, createdBefore);
    }
    @GetMapping("/backlog-age")
    public IncidentBacklogAgeResponse backlogAge(@RequestParam(required = false) String asOf,
            @RequestParam(required = false) String affectedService,
            @RequestParam(required = false) String createdFrom, @RequestParam(required = false) String createdBefore) {
        return service.backlogAge(asOf, affectedService, createdFrom, createdBefore);
    }
    @GetMapping("/backlog-oldest")
    public IncidentBacklogOldestResponse oldestBacklog(@RequestParam(required = false) String asOf,
            @RequestParam(required = false) String affectedService,
            @RequestParam(required = false) String createdFrom, @RequestParam(required = false) String createdBefore,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String severity, @RequestParam(defaultValue = "0") long minAgeSeconds,
            @RequestParam(required = false) String afterCreatedAt, @RequestParam(required = false) String afterId) {
        return service.oldestBacklog(asOf, affectedService, createdFrom, createdBefore, limit, severity, minAgeSeconds,
                afterCreatedAt, afterId);
    }
    @GetMapping("/resolution")
    public IncidentResolutionResponse resolution(@RequestParam(required = false) String affectedService,
            @RequestParam(required = false) String createdFrom, @RequestParam(required = false) String createdBefore) {
        return service.resolution(affectedService, createdFrom, createdBefore);
    }
    @GetMapping("/services")
    public IncidentServiceReportPage services(@RequestParam(required = false) String affectedService,
            @RequestParam(required = false) String createdFrom, @RequestParam(required = false) String createdBefore,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.services(affectedService, createdFrom, createdBefore, page, size);
    }
}
