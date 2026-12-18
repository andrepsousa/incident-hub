package com.andrepereira.incidenthub.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateIncidentNoteRequest(@NotBlank @Size(max = 5000) String content) {}
