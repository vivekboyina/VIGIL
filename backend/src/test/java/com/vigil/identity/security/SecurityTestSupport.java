package com.vigil.identity.security;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

public abstract class SecurityTestSupport {
    private static final String TEST_KEY = generateKey();

    @DynamicPropertySource
    static void securityProperties(DynamicPropertyRegistry registry) {
        registry.add("vigil.security.jwt-secret", () -> TEST_KEY);
        registry.add("vigil.scheduling.enabled", () -> false);
    }

    static String generateKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
