package com.andrepereira.incidenthub.domain;

import com.andrepereira.incidenthub.exception.InvalidIncidentStatusTransitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class IncidentStatusTransitionTest {

    static Stream<org.junit.jupiter.params.provider.Arguments> transitions() {
        return Arrays.stream(IncidentStatus.values()).flatMap(from ->
                Arrays.stream(IncidentStatus.values()).map(to ->
                        org.junit.jupiter.params.provider.Arguments.of(from, to)));
    }

    @ParameterizedTest
    @MethodSource("transitions")
    void enforcesLifecycleWithoutChangingIncidentOnRejection(IncidentStatus from, IncidentStatus to) {
        Incident incident = incidentAt(from);
        var previousUpdatedAt = incident.getUpdatedAt();
        var previousResolvedAt = incident.getResolvedAt();
        boolean allowed = switch (from) {
            case OPEN -> to == IncidentStatus.INVESTIGATING;
            case INVESTIGATING -> to == IncidentStatus.IDENTIFIED;
            case IDENTIFIED -> to == IncidentStatus.MONITORING;
            case MONITORING -> to == IncidentStatus.RESOLVED;
            case RESOLVED -> to == IncidentStatus.CLOSED;
            case CLOSED -> false;
        };

        if (allowed) {
            incident.changeStatus(to);
            assertEquals(to, incident.getStatus());
            assertFalse(incident.getUpdatedAt().isBefore(previousUpdatedAt));
            if (to == IncidentStatus.RESOLVED) {
                assertEquals(incident.getUpdatedAt(), incident.getResolvedAt());
            } else {
                assertEquals(previousResolvedAt, incident.getResolvedAt());
            }
        } else {
            assertThrows(InvalidIncidentStatusTransitionException.class, () -> incident.changeStatus(to));
            assertEquals(from, incident.getStatus());
            assertEquals(previousUpdatedAt, incident.getUpdatedAt());
            assertEquals(previousResolvedAt, incident.getResolvedAt());
        }
    }

    @Test
    void rejectsNullStatus() {
        Incident incident = incidentAt(IncidentStatus.OPEN);
        assertThrows(InvalidIncidentStatusTransitionException.class, () -> incident.changeStatus(null));
        assertEquals(IncidentStatus.OPEN, incident.getStatus());
    }

    private Incident incidentAt(IncidentStatus status) {
        Incident incident = new Incident("INC-2026-00001", "Queue stopped", "No messages consumed",
                IncidentSeverity.P2_HIGH, "QueueHandler");
        for (IncidentStatus next : IncidentStatus.values()) {
            if (incident.getStatus() == status) {
                break;
            }
            if (next != IncidentStatus.OPEN) {
                incident.changeStatus(next);
            }
        }
        return incident;
    }
}
