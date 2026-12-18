package com.andrepereira.incidenthub.service;

import com.andrepereira.incidenthub.domain.IncidentNote;
import com.andrepereira.incidenthub.dto.CreateIncidentNoteRequest;
import com.andrepereira.incidenthub.dto.IncidentNoteResponse;
import com.andrepereira.incidenthub.exception.IncidentNotFoundException;
import com.andrepereira.incidenthub.repository.IncidentNoteRepository;
import com.andrepereira.incidenthub.repository.IncidentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentNoteService {
    private final IncidentRepository incidents;
    private final IncidentNoteRepository notes;

    public IncidentNoteService(IncidentRepository incidents, IncidentNoteRepository notes) {
        this.incidents = incidents;
        this.notes = notes;
    }

    @Transactional
    public IncidentNoteResponse create(String code, CreateIncidentNoteRequest request) {
        var incident = incidents.findByCode(code).orElseThrow(() -> new IncidentNotFoundException(code));
        return IncidentNoteResponse.from(notes.save(new IncidentNote(incident, request.content())));
    }
}
