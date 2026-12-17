package com.vigil.identity.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
class BCryptPasswordEncoderConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new PasswordEncoder() {
            private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);

            @Override
            public String encode(CharSequence password) {
                return bcrypt.encode(bcryptInput(password));
            }

            @Override
            public boolean matches(CharSequence password, String hash) {
                return bcrypt.matches(bcryptInput(password), hash);
            }
        };
    }

    // BCrypt accepts at most 72 bytes. A fixed-width prehash preserves all characters in the API's range.
    private static String bcryptInput(CharSequence password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-384");
            digest.update("VIGIL password v1\0".getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest.digest(password.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Password hashing is unavailable.", ex);
        }
    }
}
