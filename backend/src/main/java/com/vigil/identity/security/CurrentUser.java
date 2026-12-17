package com.vigil.identity.security;

import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

public record CurrentUser(UUID id) {
    public static CurrentUser from(Jwt principal) {
        return new CurrentUser(UUID.fromString(principal.getSubject()));
    }
}
