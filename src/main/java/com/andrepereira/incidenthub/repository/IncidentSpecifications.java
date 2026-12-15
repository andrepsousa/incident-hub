package com.andrepereira.incidenthub.repository;

import com.andrepereira.incidenthub.domain.Incident;
import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import java.util.ArrayList;
import java.util.Locale;

public final class IncidentSpecifications {
    private IncidentSpecifications() {}

    public static Specification<Incident> matching(IncidentStatus status, IncidentSeverity severity,
                                                    String affectedService) {
        return (root, query, builder) -> {
            var predicates = new ArrayList<Predicate>();
            if (status != null) predicates.add(builder.equal(root.get("status"), status));
            if (severity != null) predicates.add(builder.equal(root.get("severity"), severity));
            if (affectedService != null) {
                predicates.add(builder.equal(builder.lower(root.get("affectedService")),
                        affectedService.toLowerCase(Locale.ROOT)));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
