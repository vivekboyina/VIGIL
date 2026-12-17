package com.vigil;

import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

final class ProductionConfiguration {
    private static final Pattern DIRECT_TLS_DATABASE = Pattern.compile(
            "jdbc:postgresql://(?![^:/]*-pooler\\.)[a-zA-Z0-9.-]+:[0-9]{1,5}/vigil_db"
                    + "\\?sslmode=verify-full&sslfactory=org\\.postgresql\\.ssl\\.DefaultJavaSSLFactory"
                    + "&connectTimeout=10&socketTimeout=30");

    private ProductionConfiguration() {}

    static void verify(Environment environment) {
        if (!environment.acceptsProfiles(Profiles.of("production"))) {
            return;
        }
        if (environment.getProperty("vigil.scheduling.enabled", Boolean.class, false)
                || environment.getProperty("vigil.probes.socks-port", Integer.class, 0) != 0) {
            throw new IllegalStateException("Monitoring requires a verified restricted egress deployment. Keep production scheduling and probe transport disabled.");
        }
        require(environment, "vigil.security.jwt-secret", "JWT_SECRET");
        require(environment, "spring.datasource.username", "DB_USER");
        require(environment, "spring.datasource.password", "DB_PASSWORD");
        if (!DIRECT_TLS_DATABASE.matcher(environment.getProperty("spring.datasource.url", "")).matches()) {
            throw new IllegalStateException("Production requires a direct vigil_db JDBC endpoint with verified TLS.");
        }
        if (!httpsOrigin(environment.getProperty("vigil.security.cors-allowed-origin", ""))) {
            throw new IllegalStateException("Production CORS_ALLOWED_ORIGIN must be one HTTPS origin.");
        }
        String mode = environment.getProperty("vigil.notifications.mode", "off");
        if ("off".equals(mode)) {
            return;
        }
        if (!"smtp".equals(mode)) {
            throw new IllegalStateException("Production notifications must use off or smtp mode.");
        }
        require(environment, "spring.mail.host", "SMTP_HOST");
        require(environment, "vigil.notifications.from", "SMTP_FROM");
        require(environment, "spring.mail.username", "SMTP_USERNAME");
        require(environment, "spring.mail.password", "SMTP_PASSWORD");
        Map<String, String> mail = Binder.get(environment)
                .bind("spring.mail.properties", Bindable.mapOf(String.class, String.class)).orElse(Map.of());
        if (!"true".equals(mail.get("mail.smtp.auth")) || !"true".equals(mail.get("mail.smtp.starttls.enable"))
                || !"true".equals(mail.get("mail.smtp.starttls.required"))
                || !"true".equals(mail.get("mail.smtp.ssl.checkserveridentity"))) {
            throw new IllegalStateException("Production SMTP requires authentication and verified STARTTLS.");
        }
    }

    private static void require(Environment environment, String property, String variable) {
        if (environment.getProperty(property, "").isBlank()) {
            throw new IllegalStateException(variable + " is required in production.");
        }
    }

    private static boolean httpsOrigin(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null
                    && value.equals("https://" + uri.getRawAuthority());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
