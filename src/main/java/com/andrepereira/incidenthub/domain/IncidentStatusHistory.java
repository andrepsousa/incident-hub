package com.andrepereira.incidenthub.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "incident_status_history")
public class IncidentStatusHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incident_id", nullable = false, updatable = false)
    private Incident incident;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, length = 20, updatable = false)
    private IncidentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20, updatable = false)
    private IncidentStatus toStatus;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    protected IncidentStatusHistory() {}

    public IncidentStatusHistory(Incident incident, IncidentStatus fromStatus) {
        this.incident = incident;
        this.fromStatus = fromStatus;
        this.toStatus = incident.getStatus();
        this.changedAt = incident.getUpdatedAt();
    }

    public Long getId() { return id; }
    public IncidentStatus getFromStatus() { return fromStatus; }
    public IncidentStatus getToStatus() { return toStatus; }
    public LocalDateTime getChangedAt() { return changedAt; }
}
