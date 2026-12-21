package com.andrepereira.incidenthub.dto;

import java.util.List;

public record CurrentUserResponse(String username, List<String> roles) {}
