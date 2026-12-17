package com.vigil.identity.api;

import com.vigil.identity.AppUser;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String email) {
    public static UserResponse from(AppUser source) {
        return new UserResponse(
                source.getId(),
                source.getEmail());
    }
}
