package com.vigil.api;

import com.vigil.identity.api.LoginRequest;
import com.vigil.identity.api.RegisterRequest;
import com.vigil.monitors.api.CreateMonitorRequest;
import com.vigil.monitors.api.UpdateMonitorRequest;
import com.vigil.reporting.api.TimeWindow;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class DtoValidationTests {
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    private CreateMonitorRequest monitor() {
        CreateMonitorRequest dto = new CreateMonitorRequest();
        dto.setName("  Status  ");
        dto.setUrl("https://example.org/health");
        dto.setIntervalSeconds(60);
        dto.setExpectedStatus(200);
        return dto;
    }

    @ParameterizedTest
    @CsvSource({"11,false", "12,true", "128,true", "129,false"})
    void credentialsRespectBoundaries(int length, boolean valid) {
        String password = "a".repeat(length);
        var request = new RegisterRequest("  USER@Example.Org ", password);
        assertThat(request.email()).isEqualTo("user@example.org");
        assertThat(request.password()).isEqualTo(password);
        assertThat(VALIDATOR.validate(request).isEmpty()).isEqualTo(valid);
        assertThat(VALIDATOR.validate(new LoginRequest(request.email(), password)).isEmpty()).isEqualTo(valid);
        assertThat(request.toString()).doesNotContain(password);
    }

    @Test
    void validatesRequiredFieldsAndNormalizedName() {
        assertThat(VALIDATOR.validate(new RegisterRequest("invalid", null))).hasSize(2);
        assertThat(VALIDATOR.validate(new CreateMonitorRequest())).hasSize(4);
        CreateMonitorRequest dto = monitor();
        assertThat(dto.getName()).isEqualTo("Status");
        assertThat(dto.getAlertsEnabled()).isFalse();
        for (int length : new int[]{0, 1, 80, 81}) {
            dto.setName("n".repeat(length));
            assertThat(VALIDATOR.validate(dto).isEmpty()).isEqualTo(length == 1 || length == 80);
        }
        var patch = new UpdateMonitorRequest();
        assertThat(VALIDATOR.validate(patch)).isNotEmpty();
        patch.setAlertsEnabled(false);
        assertThat(VALIDATOR.validate(patch)).isEmpty();
        assertThat(patch.getName()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"59,200,false", "60,200,true", "86400,599,true", "86401,200,false", "60,199,false", "60,600,false"})
    void monitorNumericBounds(int interval, int status, boolean valid) {
        var dto = monitor();
        dto.setIntervalSeconds(interval);
        dto.setExpectedStatus(status);
        assertThat(VALIDATOR.validate(dto).isEmpty()).isEqualTo(valid);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://example.org:80/", "HTTPS://status.example.org:443/p?q=1",
            "http://8.8.8.8", "https://[2606:4700:4700::1111]/", "https://probe.example.invalid/check"})
    void acceptsPublicUrlSyntaxWithoutResolving(String url) {
        var dto = monitor();
        dto.setUrl(url);
        assertThat(VALIDATOR.validate(dto)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/path", "https:/missing", "file:///tmp/test", "https://user:pw@example.org",
            "https://example.org/#section", "https://example.org:80", "http://example.org:",
            "http://example.org:080", "https://bad host/", "https://host%40example.org/",
            "https://example.org/%GG", "http://127.0.0.1", "http://10.0.0.1", "http://169.254.169.254",
            "http://192.168.1.1", "http://192.0.2.8", "http://0x7f000001", "http://2130706433",
            "http://127.1", "http://0177.0.0.1", "http://[::1]", "http://[::ffff:127.0.0.1]",
            "http://[fe80::1%25eth0]", "http://localhost.", "https://one.localhost/test", "https://[2001:db8::1]"})
    void rejectsUnsafeOrMalformedSyntax(String url) {
        var dto = monitor();
        dto.setUrl(url);
        assertThat(VALIDATOR.validate(dto)).extracting(v -> v.getPropertyPath().toString()).contains("url");
    }

    @Test
    void urlLengthIncludesPathAndQuery() {
        String prefix = "https://example.org/?q=";
        var dto = monitor();
        dto.setUrl(prefix + "a".repeat(2048 - prefix.length()));
        assertThat(VALIDATOR.validate(dto)).isEmpty();
        dto.setUrl(dto.getUrl() + "b");
        assertThat(VALIDATOR.validate(dto)).hasSize(1);
    }

    @Test
    void paginationAndWindowUseContractBounds() {
        assertThat(new PageRequestDto(null, null).limit()).isEqualTo(25);
        assertThat(VALIDATOR.validate(new PageRequestDto(25, " "))).hasSize(1);
        for (int limit : new int[]{0, 1, 100, 101}) {
            assertThat(VALIDATOR.validate(new PageRequestDto(limit, null)).isEmpty()).isEqualTo(limit == 1 || limit == 100);
        }
        Instant from = Instant.EPOCH;
        Instant end = from.plus(Duration.ofDays(30));
        assertThat(new TimeWindow(null, null).withDefaultEndingAt(end)).isEqualTo(new TimeWindow(end.minusSeconds(86400), end));
        assertThat(VALIDATOR.validate(new TimeWindow(from, end))).isEmpty();
        for (var window : new TimeWindow[]{new TimeWindow(null, end), new TimeWindow(from, null),
                new TimeWindow(from, from), new TimeWindow(end, from), new TimeWindow(from, end.plusNanos(1))}) {
            assertThat(VALIDATOR.validate(window)).hasSize(1);
        }
    }
}
