package com.vigil.identity.security;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

@Component
public class JwtTokens {
    private final JwtEncoder encoder;
    private final int lifetimeSeconds;

    public JwtTokens(JwtEncoder encoder, @Value("${vigil.security.jwt-expiration-seconds}") int lifetimeSeconds) {
        if (lifetimeSeconds < 1 || lifetimeSeconds > 900) {
            throw new IllegalStateException("JWT_EXPIRATION_SECONDS must be between 1 and 900.");
        }
        this.encoder = encoder;
        this.lifetimeSeconds = lifetimeSeconds;
    }

    public String issue(UUID userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfiguration.ISSUER).audience(List.of(JwtConfiguration.AUDIENCE))
                .subject(userId.toString()).issuedAt(now).expiresAt(now.plusSeconds(lifetimeSeconds))
                .claim("scope", JwtConfiguration.SCOPE).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    public int lifetimeSeconds() {
        return lifetimeSeconds;
    }
}
