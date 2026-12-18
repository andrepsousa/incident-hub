package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.dto.CreateIncidentNoteRequest;
import com.andrepereira.incidenthub.dto.IncidentNoteResponse;
import com.andrepereira.incidenthub.service.IncidentNoteService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/incidents/{code}/notes")
public class IncidentNoteController {
    private final IncidentNoteService service;

    public IncidentNoteController(IncidentNoteService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<IncidentNoteResponse> create(@PathVariable String code,
            @Valid @RequestBody CreateIncidentNoteRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(code, request));
    }
}
