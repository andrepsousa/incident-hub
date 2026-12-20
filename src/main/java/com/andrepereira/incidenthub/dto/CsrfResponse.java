package com.andrepereira.incidenthub.dto;

public record CsrfResponse(String token, String headerName, String parameterName) {}
