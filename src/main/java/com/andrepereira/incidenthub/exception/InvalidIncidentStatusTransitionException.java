package com.andrepereira.incidenthub.exception;

import com.andrepereira.incidenthub.domain.IncidentStatus;

public class InvalidIncidentStatusTransitionException extends RuntimeException {

    public InvalidIncidentStatusTransitionException(IncidentStatus current, IncidentStatus target) {
        super("Invalid incident status transition: %s -> %s".formatted(current, target));
    }
}
