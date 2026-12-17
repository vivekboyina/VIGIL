package com.vigil.identity.api;

public record LoginResponse(String accessToken, String tokenType, int expiresIn) {
    public LoginResponse(String accessToken) {
        this(accessToken, "Bearer", 900);
    }

    @Override
    public String toString() {
        return "LoginResponse[redacted]";
    }
}
