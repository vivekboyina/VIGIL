package com.vigil.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.checking.CheckOutcome;
import com.vigil.checking.CheckResult;
import com.vigil.checking.FailureReason;
import com.vigil.checking.api.CheckResponse;
import com.vigil.identity.AppUser;
import com.vigil.identity.api.LoginResponse;
import com.vigil.identity.api.UserResponse;
import com.vigil.incidents.Incident;
import com.vigil.incidents.api.IncidentResponse;
import com.vigil.monitors.Monitor;
import com.vigil.monitors.MonitorState;
import com.vigil.monitors.api.MonitorResponse;
import com.vigil.reporting.api.AnalyticsResponse;
import com.vigil.reporting.api.DashboardResponse;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class DtoMappingTests {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    private void hasExactlyFields(Object dto, String... names) {
        JsonNode node = json.valueToTree(dto);
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        assertThat(actual).containsExactlyInAnyOrder(names);
    }

    @Test
    void mapsOnlyThePublicEntityFields() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID userId = UUID.randomUUID(), monitorId = UUID.randomUUID(), checkId = UUID.randomUUID(), incidentId = UUID.randomUUID();
        AppUser owner = new AppUser("operator@example.org", "secret-hash");
        ReflectionTestUtils.setField(owner, "id", userId);
        var user = UserResponse.from(owner);
        assertThat(user).isEqualTo(new UserResponse(userId, owner.getEmail()));
        hasExactlyFields(user, "id", "email");

        Monitor entity = new Monitor(owner, "API", "https://example.org", 120, 204, true, now);
        ReflectionTestUtils.setField(entity, "id", monitorId);
        ReflectionTestUtils.setField(entity, "createdAt", now);
        ReflectionTestUtils.setField(entity, "updatedAt", now);
        var monitor = MonitorResponse.from(entity);
        assertThat(monitor).isEqualTo(new MonitorResponse(monitorId, "API", "https://example.org", 120, 204,
                true, true, MonitorState.UNKNOWN, null, now, now));
        hasExactlyFields(monitor, "id", "name", "url", "intervalSeconds", "expectedStatus", "alertsEnabled",
                "enabled", "state", "lastCheckedAt", "createdAt", "updatedAt");

        CheckResult observation = new CheckResult(entity, now, now.plusMillis(120), 120, CheckOutcome.DOWN,
                502, FailureReason.STATUS_MISMATCH, 204, "https://example.org/previous");
        ReflectionTestUtils.setField(observation, "id", checkId);
        var check = CheckResponse.from(observation);
        assertThat(check).isEqualTo(new CheckResponse(checkId, now, now.plusMillis(120), 120, CheckOutcome.DOWN,
                502, FailureReason.STATUS_MISMATCH, "https://example.org/previous", 204));
        hasExactlyFields(check, "id", "startedAt", "completedAt", "durationMs", "outcome", "statusCode",
                "failureReason", "targetUrl", "expectedStatus");

        Incident outage = new Incident(entity, now, FailureReason.TIMEOUT);
        ReflectionTestUtils.setField(outage, "id", incidentId);
        var incident = IncidentResponse.from(outage.getId(), monitorId, outage.getOpenedAt(),
                outage.getRecoveredAt(), outage.getOpeningReason(), now.plusSeconds(5));
        assertThat(incident).isEqualTo(new IncidentResponse(incidentId, monitorId, now, null, FailureReason.TIMEOUT, 5000));
        hasExactlyFields(incident, "id", "monitorId", "openedAt", "recoveredAt", "openingReason", "durationMs");
    }

    @Test
    void responseEnvelopesRetainNullMetricsAndCursor() {
        var start = Instant.EPOCH;
        var end = start.plusSeconds(3600);
        var bucket = new AnalyticsResponse.Bucket(start, end, 0, 0, 0, null, null, null, null, null);
        var analytics = new AnalyticsResponse(start, end, 0, 0, 0, null, null, null, null, null, List.of(bucket));
        var dashboard = new DashboardResponse(end, new DashboardResponse.Counts(1, 0, 0, 0), 0, analytics);
        hasExactlyFields(dashboard, "asOf", "counts", "openIncidentCount", "analytics");
        hasExactlyFields(dashboard.counts(), "unknown", "up", "down", "paused");
        assertThat(json.valueToTree(dashboard).at("/analytics/buckets/0/avgDurationMs").isNull()).isTrue();
        hasExactlyFields(new PageResponse<>(List.of(), null), "items", "nextCursor");
        var token = new LoginResponse("token-marker");
        assertThat(token.expiresIn()).isEqualTo(900);
        assertThat(token.tokenType()).isEqualTo("Bearer");
        assertThat(token.toString()).doesNotContain("token-marker");
    }
}
