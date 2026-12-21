package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.dto.CreateIncidentNoteRequest;
import com.andrepereira.incidenthub.dto.IncidentNotePageResponse;
import com.andrepereira.incidenthub.dto.IncidentNoteResponse;
import com.andrepereira.incidenthub.service.IncidentNoteService;
import jakarta.validation.Valid;
import java.security.Principal;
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

    @GetMapping
    public ResponseEntity<IncidentNotePageResponse> findAll(@PathVariable String code,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(service.findAll(code, page, size));
    }

    @PostMapping
    public ResponseEntity<IncidentNoteResponse> create(@PathVariable String code,
            @Valid @RequestBody CreateIncidentNoteRequest request, Principal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(code, request, principal.getName()));
    }
}
