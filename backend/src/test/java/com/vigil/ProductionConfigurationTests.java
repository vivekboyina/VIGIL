package com.vigil;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigurationTests {
    private static final String DATABASE = "jdbc:postgresql://database.example.test:5432/vigil_db"
            + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&connectTimeout=10&socketTimeout=30";

    @Test
    void acceptsAProductionApiWithMonitoringDisabled() {
        assertThatCode(() -> ProductionConfiguration.verify(production())).doesNotThrowAnyException();
    }

    @Test
    void leavesLocalSchedulingAndFixturesAvailable() {
        var environment = new MockEnvironment().withProperty("vigil.scheduling.enabled", "true")
                .withProperty("vigil.probes.socks-port", "1080").withProperty("vigil.notifications.mode", "mock");
        assertThatCode(() -> ProductionConfiguration.verify(environment)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({
            "vigil.scheduling.enabled,true,verified restricted egress",
            "vigil.probes.socks-port,1080,verified restricted egress",
            "vigil.security.jwt-secret,'',JWT_SECRET is required",
            "spring.datasource.password,'',DB_PASSWORD is required",
            "spring.datasource.url,jdbc:postgresql://database.example.test:5432/vigil_db,verified TLS",
            "vigil.security.cors-allowed-origin,http://vigil.example.test,HTTPS origin",
            "vigil.security.cors-allowed-origin,https://vigil.example.test/path,HTTPS origin",
            "vigil.notifications.mode,mock,off or smtp mode"
    })
    void rejectsUnsafeSettings(String property, String value, String expected) {
        var environment = production().withProperty(property, value);
        assertThatThrownBy(() -> ProductionConfiguration.verify(environment))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(expected);
    }

    @Test
    void rejectsATransactionPooledEndpointForSessionLocks() {
        var environment = production().withProperty("spring.datasource.url",
                DATABASE.replace("database.example", "database-pooler.example"));
        assertThatThrownBy(() -> ProductionConfiguration.verify(environment)).hasMessageContaining("direct vigil_db");
    }

    @Test
    void requiresAuthenticatedSmtpAndVerifiedStartTls() {
        var environment = production().withProperty("vigil.notifications.mode", "smtp")
                .withProperty("spring.mail.host", "mail.example.test")
                .withProperty("vigil.notifications.from", "alerts@example.test")
                .withProperty("spring.mail.username", "user")
                .withProperty("spring.mail.password", "test-value")
                .withProperty("spring.mail.properties[mail.smtp.auth]", "true")
                .withProperty("spring.mail.properties[mail.smtp.starttls.enable]", "true")
                .withProperty("spring.mail.properties[mail.smtp.starttls.required]", "true")
                .withProperty("spring.mail.properties[mail.smtp.ssl.checkserveridentity]", "true");
        assertThatCode(() -> ProductionConfiguration.verify(environment)).doesNotThrowAnyException();
        environment.setProperty("spring.mail.properties[mail.smtp.starttls.required]", "false");
        assertThatThrownBy(() -> ProductionConfiguration.verify(environment)).hasMessageContaining("verified STARTTLS");
    }

    private static MockEnvironment production() {
        var environment = new MockEnvironment().withProperty("spring.datasource.url", DATABASE)
                .withProperty("spring.datasource.username", "user").withProperty("spring.datasource.password", "test-value")
                .withProperty("vigil.security.jwt-secret", "test-value")
                .withProperty("vigil.security.cors-allowed-origin", "https://vigil.example.test");
        environment.setActiveProfiles("production");
        return environment;
    }
}
