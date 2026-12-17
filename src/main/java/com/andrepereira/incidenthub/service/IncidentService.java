package com.andrepereira.incidenthub.service;

import com.andrepereira.incidenthub.domain.Incident;
import com.andrepereira.incidenthub.domain.IncidentStatusHistory;
import com.andrepereira.incidenthub.repository.IncidentStatusHistoryRepository;
import com.andrepereira.incidenthub.dto.CreateIncidentRequest;
import com.andrepereira.incidenthub.dto.IncidentResponse;
import com.andrepereira.incidenthub.dto.IncidentStatusHistoryResponse;
import java.util.List;
import com.andrepereira.incidenthub.dto.UpdateIncidentStatusRequest;
import com.andrepereira.incidenthub.exception.IncidentNotFoundException;
import com.andrepereira.incidenthub.repository.IncidentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Sort;

import com.andrepereira.incidenthub.dto.IncidentPageResponse;
import com.andrepereira.incidenthub.exception.InvalidIncidentQueryException;
import org.springframework.data.domain.PageRequest;
import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.repository.IncidentSpecifications;
import java.time.Year;

@Service
public class IncidentService {

    private final IncidentRepository incidentRepository;
    private final IncidentStatusHistoryRepository historyRepository;

    public IncidentService(IncidentRepository incidentRepository, IncidentStatusHistoryRepository historyRepository) {
        this.incidentRepository = incidentRepository;
        this.historyRepository = historyRepository;
    }

    @Transactional
    public IncidentResponse create(CreateIncidentRequest request) {

        String code = generateIncidentCode();

        Incident incident = new Incident(
                code,
                request.title(),
                request.description(),
                request.severity(),
                request.affectedService()
        );

        Incident savedIncident = incidentRepository.save(incident);

        return IncidentResponse.from(savedIncident);
    }

    private String generateIncidentCode() {

        Long sequence = incidentRepository.nextCodeSequence();
        int currentYear = Year.now().getValue();

        return "INC-%d-%05d".formatted(currentYear, sequence);
    }

    @Transactional(readOnly = true)
    public IncidentPageResponse findAll(int page, int size, IncidentStatus status,
                                        IncidentSeverity severity, String affectedService) {
        if (page < 0 || size < 1 || size > 100) {
            throw new InvalidIncidentQueryException("page must be >= 0 and size must be between 1 and 100");
        }
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new InvalidIncidentQueryException("Requested page exceeds the supported offset");
        }
        if (affectedService != null) {
            affectedService = affectedService.strip();
            if (affectedService.isEmpty() || affectedService.length() > 100) {
                throw new InvalidIncidentQueryException("affectedService must contain between 1 and 100 characters");
            }
        }
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        var specification = IncidentSpecifications.matching(status, severity, affectedService);
        return IncidentPageResponse.from(incidentRepository.findAll(specification, pageable).map(IncidentResponse::from));
    }

    @Transactional
    public IncidentResponse updateStatus(String code, UpdateIncidentStatusRequest request) {
        Incident incident = incidentRepository.findByCodeForUpdate(code)
                .orElseThrow(() -> new IncidentNotFoundException(code));
        IncidentStatus previousStatus = incident.getStatus();
        incident.changeStatus(request.status());
        historyRepository.save(new IncidentStatusHistory(incident, previousStatus));
        return IncidentResponse.from(incident);
    }

    @Transactional(readOnly = true)
    public List<IncidentStatusHistoryResponse> findStatusHistory(String code) {
        Incident incident = getByCode(code);
        return historyRepository.findByIncidentIdOrderByIdAsc(incident.getId()).stream()
                .map(IncidentStatusHistoryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public IncidentResponse findByCode(String code) {
        return IncidentResponse.from(getByCode(code));
    }

    private Incident getByCode(String code) {

        return incidentRepository
                .findByCode(code)
                .orElseThrow(() ->
                        new IncidentNotFoundException(code)
                );
    }
}
