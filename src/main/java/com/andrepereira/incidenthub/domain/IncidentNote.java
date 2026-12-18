package com.andrepereira.incidenthub.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "incident_notes")
public class IncidentNote {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incident_id", nullable = false, updatable = false)
    private Incident incident;

    @Column(nullable = false, length = 5000, updatable = false)
    private String content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected IncidentNote() {}

    public IncidentNote(Incident incident, String content) {
        if (content == null || content.isBlank() || content.length() > 5000) {
            throw new IllegalArgumentException("Note content must contain between 1 and 5000 characters");
        }
        this.incident = java.util.Objects.requireNonNull(incident);
        this.content = content.strip();
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getContent() { return content; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
