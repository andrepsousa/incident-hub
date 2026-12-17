package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.dto.CreateIncidentRequest;
import com.andrepereira.incidenthub.dto.IncidentResponse;
import com.andrepereira.incidenthub.dto.UpdateIncidentStatusRequest;
import org.springframework.web.bind.annotation.PatchMapping;
import com.andrepereira.incidenthub.service.IncidentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import com.andrepereira.incidenthub.dto.IncidentPageResponse;
import com.andrepereira.incidenthub.dto.IncidentStatusHistoryResponse;
import java.util.List;
import org.springframework.web.bind.annotation.RequestParam;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.domain.IncidentSeverity;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentService incidentService;

    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @PostMapping
    public ResponseEntity<IncidentResponse> create(
            @Valid @RequestBody CreateIncidentRequest request
    ) {

        IncidentResponse response = incidentService.create(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @GetMapping
    public ResponseEntity<IncidentPageResponse> findAll(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) IncidentSeverity severity,
            @RequestParam(required = false) String affectedService) {

        return ResponseEntity.ok(
                incidentService.findAll(page, size, status, severity, affectedService)
        );
    }

    @PatchMapping("/{code}/status")
    public ResponseEntity<IncidentResponse> updateStatus(
            @PathVariable String code,
            @Valid @RequestBody UpdateIncidentStatusRequest request
    ) {
        return ResponseEntity.ok(incidentService.updateStatus(code, request));
    }

    @GetMapping("/{code}")
    public ResponseEntity<IncidentResponse> findByCode(
            @PathVariable String code
    ) {

        return ResponseEntity.ok(
                incidentService.findByCode(code)
        );
    }

    @GetMapping("/{code}/status-history")
    public ResponseEntity<List<IncidentStatusHistoryResponse>> findStatusHistory(@PathVariable String code) {
        return ResponseEntity.ok(incidentService.findStatusHistory(code));
    }
}
