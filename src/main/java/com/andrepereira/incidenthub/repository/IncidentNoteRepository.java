package com.andrepereira.incidenthub.repository;

import com.andrepereira.incidenthub.domain.IncidentNote;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IncidentNoteRepository extends JpaRepository<IncidentNote, Long> {}
