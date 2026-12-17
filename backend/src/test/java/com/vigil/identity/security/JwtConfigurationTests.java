package com.vigil.identity.security;

import java.util.Base64;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtConfigurationTests {
    private final JwtConfiguration configuration = new JwtConfiguration();

    @Test
    void rejectsMissingAndUndersizedSigningKeys() {
        assertThatThrownBy(() -> configuration.jwtSigningKey(""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_SECRET must decode to at least 32 bytes.");
        assertThatThrownBy(() -> configuration.jwtSigningKey(Base64.getEncoder().encodeToString(new byte[31])))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_SECRET must decode to at least 32 bytes.");
    }

    @Test
    void rejectsMalformedKeysWithoutEchoingTheValue() {
        assertThatThrownBy(() -> configuration.jwtSigningKey("invalid-key-marker!"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_SECRET must be Base64-encoded.")
                .hasNoCause();
    }

    @Test
    void acceptsTheMinimumLengthForHs256() {
        var key = configuration.jwtSigningKey(Base64.getEncoder().encodeToString(new byte[32]));
        assertThat(key.getAlgorithm()).isEqualTo("HmacSHA256");
        assertThat(key.getEncoded()).hasSize(32);
    }
}
