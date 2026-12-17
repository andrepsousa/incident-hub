package com.andrepereira.incidenthub.repository;

import com.andrepereira.incidenthub.domain.IncidentStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
import java.util.List;

public interface IncidentStatusHistoryRepository extends JpaRepository<IncidentStatusHistory, Long> {
    List<IncidentStatusHistory> findByIncidentIdOrderByIdAsc(UUID incidentId);
}
