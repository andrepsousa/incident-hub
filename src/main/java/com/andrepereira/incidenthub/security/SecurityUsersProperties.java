package com.andrepereira.incidenthub.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("app.security")
@Validated
public record SecurityUsersProperties(@NotNull @Valid Account operator, @NotNull @Valid Account viewer) {
    @AssertTrue(message = "Operator and viewer usernames must be distinct, ignoring case")
    public boolean isDistinctUsernames() {
        return operator == null || viewer == null || operator.username() == null || viewer.username() == null
                || !operator.username().equalsIgnoreCase(viewer.username());
    }

    public record Account(
            @Pattern(regexp = "[^:\\s]{1,100}") @NotNull String username,
            @Pattern(regexp = "\\$2[aby]\\$(1[0-6])\\$[./A-Za-z0-9]{53}") @NotNull String passwordHash) {
        @Override public String toString() { return "Account[username=" + username + ", passwordHash=REDACTED]"; }
    }
}
