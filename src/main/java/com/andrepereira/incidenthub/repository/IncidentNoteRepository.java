package com.andrepereira.incidenthub.repository;

import com.andrepereira.incidenthub.domain.IncidentNote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

public interface IncidentNoteRepository extends JpaRepository<IncidentNote, Long> {
    Page<IncidentNote> findByIncidentId(UUID incidentId, Pageable pageable);
}
