package com.andrepereira.incidenthub.controller;

import com.andrepereira.incidenthub.dto.CurrentUserResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CurrentUserController {
    @GetMapping("/api/me")
    public CurrentUserResponse currentUser(Authentication authentication) {
        var roles = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .distinct().sorted().toList();
        return new CurrentUserResponse(authentication.getName(), roles);
    }
}
