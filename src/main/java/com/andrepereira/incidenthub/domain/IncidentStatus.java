package com.andrepereira.incidenthub.domain;

public enum IncidentStatus {

    OPEN,
    INVESTIGATING,
    IDENTIFIED,
    MONITORING,
    RESOLVED,
    CLOSED;

    public boolean canTransitionTo(IncidentStatus target) {
        return switch (this) {
            case OPEN -> target == INVESTIGATING;
            case INVESTIGATING -> target == IDENTIFIED;
            case IDENTIFIED -> target == MONITORING;
            case MONITORING -> target == RESOLVED;
            case RESOLVED -> target == CLOSED;
            case CLOSED -> false;
        };
    }
}
