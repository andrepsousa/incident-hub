package com.andrepereira.incidenthub.service;

import com.andrepereira.incidenthub.domain.IncidentNote;
import com.andrepereira.incidenthub.dto.CreateIncidentNoteRequest;
import com.andrepereira.incidenthub.dto.IncidentNoteResponse;
import com.andrepereira.incidenthub.exception.IncidentNotFoundException;
import com.andrepereira.incidenthub.repository.IncidentNoteRepository;
import com.andrepereira.incidenthub.repository.IncidentRepository;
import com.andrepereira.incidenthub.dto.IncidentNotePageResponse;
import com.andrepereira.incidenthub.exception.InvalidIncidentQueryException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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

    @Transactional(readOnly = true)
    public IncidentNotePageResponse findAll(String code, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new InvalidIncidentQueryException("page must be >= 0 and size must be between 1 and 100");
        }
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new InvalidIncidentQueryException("Requested page exceeds the supported offset");
        }
        var incident = incidents.findByCode(code).orElseThrow(() -> new IncidentNotFoundException(code));
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "createdAt", "id"));
        return IncidentNotePageResponse.from(notes.findByIncidentId(incident.getId(), pageable)
                .map(IncidentNoteResponse::from));
    }

    @Transactional
    public IncidentNoteResponse create(String code, CreateIncidentNoteRequest request, String author) {
        var incident = incidents.findByCode(code).orElseThrow(() -> new IncidentNotFoundException(code));
        return IncidentNoteResponse.from(notes.save(new IncidentNote(incident, request.content(), author)));
    }
}
