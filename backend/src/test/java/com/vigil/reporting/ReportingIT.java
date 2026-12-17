package com.vigil.reporting;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.identity.security.JwtTokens;
import com.vigil.identity.security.SecurityTestSupport;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.when;

@SpringBootTest
@AutoConfigureMockMvc
class ReportingIT extends SecurityTestSupport {
    private static final Instant START = Instant.parse("2026-01-02T03:17:00Z");
    private static final Instant AS_OF = START.plus(Duration.ofHours(6));
    private static final String DASHBOARD = "/api/v1/dashboard";
    private final AtomicReference<Instant> now = new AtomicReference<>();
    @Autowired private JdbcTemplate db;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtTokens tokens;
    @MockitoBean private Clock clock;
    private UUID owner;
    private UUID foreignOwner;
    private String ownerToken;
    private String foreignToken;

    @BeforeEach
    void setUp() {
        now.set(AS_OF);
        when(clock.instant()).thenAnswer(call -> now.get());
        owner = user();
        foreignOwner = user();
        ownerToken = tokens.issue(owner);
        foreignToken = tokens.issue(foreignOwner);
    }

    @AfterEach
    void cleanUp() {
        db.update("delete from app_user where id in (?,?)", owner, foreignOwner);
    }

    @Test
    void returnsExactMonitorStatisticsAndClippedBucketsWithGaps() throws Exception {
        UUID monitor = monitor(owner, true, "UP");
        Instant end = START.plus(Duration.ofMinutes(135));
        check(monitor, START.minusNanos(1000), 1, "UP", 204, null);
        check(monitor, START, 100, "UP", 204, null);
        check(monitor, START.plusSeconds(1800), 300, "DOWN", 503, "STATUS_MISMATCH");
        check(monitor, START.plusSeconds(7200), 900, "DOWN", null, "TIMEOUT");
        check(monitor, end, 1, "UP", 204, null);
        check(monitor(owner, true, null), START.plusSeconds(1), 1500, "UP", 204, null);

        request(range(analytics(monitor), START, end), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(START.toString())).andExpect(jsonPath("$.to").value(end.toString()))
                .andExpect(jsonPath("$.totalChecks").value(3)).andExpect(jsonPath("$.upChecks").value(1))
                .andExpect(jsonPath("$.downChecks").value(2)).andExpect(jsonPath("$.uptimePercent").value(33.33))
                .andExpect(jsonPath("$.avgDurationMs").value(433.33)).andExpect(jsonPath("$.minDurationMs").value(100))
                .andExpect(jsonPath("$.maxDurationMs").value(900)).andExpect(jsonPath("$.p95DurationMs").value(840))
                .andExpect(jsonPath("$.buckets.length()").value(3))
                .andExpect(jsonPath("$.buckets[0].totalChecks").value(2))
                .andExpect(jsonPath("$.buckets[0].downChecks").value(1))
                .andExpect(jsonPath("$.buckets[0].uptimePercent").value(50))
                .andExpect(jsonPath("$.buckets[0].avgDurationMs").value(200))
                .andExpect(jsonPath("$.buckets[0].p95DurationMs").value(290))
                .andExpect(jsonPath("$.buckets[1].totalChecks").value(0))
                .andExpect(jsonPath("$.buckets[1].uptimePercent").value(nullValue()))
                .andExpect(jsonPath("$.buckets[1].avgDurationMs").value(nullValue()))
                .andExpect(jsonPath("$.buckets[1].p95DurationMs").value(nullValue()))
                .andExpect(jsonPath("$.buckets[2].from").value(START.plusSeconds(7200).toString()))
                .andExpect(jsonPath("$.buckets[2].to").value(end.toString()))
                .andExpect(jsonPath("$.buckets[2].totalChecks").value(1))
                .andExpect(jsonPath("$.buckets[2].uptimePercent").value(0));
    }

    @Test
    void dashboardWeightsEachObservationAndScopesSnapshotCountsToOwner() throws Exception {
        UUID up = monitor(owner, true, "UP");
        UUID down = monitor(owner, true, "DOWN");
        UUID paused = monitor(owner, false, "DOWN");
        monitor(owner, true, null);
        UUID foreign = monitor(foreignOwner, true, "UP");
        check(up, START, 100, "UP", 204, null);
        check(down, START, 200, "DOWN", null, "DNS_ERROR");
        check(down, START.plusSeconds(900), 400, "DOWN", 500, "STATUS_MISMATCH");
        check(paused, START.plusSeconds(1800), 800, "DOWN", null, "TIMEOUT");
        check(foreign, START.plusSeconds(1), 9999, "UP", 204, null);
        incident(up, START.minusSeconds(100), START.minusSeconds(50));
        incident(paused, START.minusSeconds(100), null);
        incident(foreign, START.minusSeconds(100), null);

        request(range(DASHBOARD, START, START.plusSeconds(3600)), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value(AS_OF.toString()))
                .andExpect(jsonPath("$.counts.unknown").value(1)).andExpect(jsonPath("$.counts.up").value(1))
                .andExpect(jsonPath("$.counts.down").value(1)).andExpect(jsonPath("$.counts.paused").value(1))
                .andExpect(jsonPath("$.openIncidentCount").value(1))
                .andExpect(jsonPath("$.analytics.totalChecks").value(4)).andExpect(jsonPath("$.analytics.upChecks").value(1))
                .andExpect(jsonPath("$.analytics.downChecks").value(3))
                .andExpect(jsonPath("$.analytics.uptimePercent").value(25))
                .andExpect(jsonPath("$.analytics.avgDurationMs").value(375))
                .andExpect(jsonPath("$.analytics.minDurationMs").value(100))
                .andExpect(jsonPath("$.analytics.maxDurationMs").value(800))
                .andExpect(jsonPath("$.analytics.p95DurationMs").value(740));
    }

    @Test
    void retainsNullMetricsForEmptyDatasetsAndCapsBucketsAtThirtyDays() throws Exception {
        UUID monitor = monitor(owner, true, null);
        request(get(analytics(monitor)), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(AS_OF.minusSeconds(86400).toString()))
                .andExpect(jsonPath("$.to").value(AS_OF.toString()))
                .andExpect(jsonPath("$.totalChecks").value(0)).andExpect(jsonPath("$.upChecks").value(0))
                .andExpect(jsonPath("$.downChecks").value(0)).andExpect(jsonPath("$.uptimePercent").value(nullValue()))
                .andExpect(jsonPath("$.avgDurationMs").value(nullValue())).andExpect(jsonPath("$.minDurationMs").value(nullValue()))
                .andExpect(jsonPath("$.maxDurationMs").value(nullValue())).andExpect(jsonPath("$.p95DurationMs").value(nullValue()))
                .andExpect(jsonPath("$.buckets.length()").value(24))
                .andExpect(jsonPath("$.buckets[23].downChecks").value(0));

        request(range(DASHBOARD, START, START.plus(Duration.ofDays(30))), foreignToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.unknown").value(0)).andExpect(jsonPath("$.openIncidentCount").value(0))
                .andExpect(jsonPath("$.analytics.totalChecks").value(0))
                .andExpect(jsonPath("$.analytics.uptimePercent").value(nullValue()))
                .andExpect(jsonPath("$.analytics.buckets.length()").value(720));

        request(get(history(monitor)), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.nextCursor").value(nullValue()));
    }

    @Test
    void preservesSubMicrosecondCutoffsInBothQueriesAndAnchors() throws Exception {
        UUID monitor = monitor(owner, true, null);
        Instant hour = START.plusSeconds(3600);
        check(monitor, START, 1, "UP", 204, null);
        UUID beforeCutoff = check(monitor, hour, 200, "UP", 204, null);
        check(monitor, hour.plusNanos(1000), 400, "DOWN", null, "CONNECTION_ERROR");
        Instant from = START.plusNanos(1);
        Instant to = hour.plusNanos(1);
        request(range(history(monitor), from, to), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(beforeCutoff.toString()));
        request(range(analytics(monitor), from, to), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalChecks").value(1))
                .andExpect(jsonPath("$.buckets.length()").value(1))
                .andExpect(jsonPath("$.buckets[0].from").value(from.toString()))
                .andExpect(jsonPath("$.buckets[0].to").value(to.toString()))
                .andExpect(jsonPath("$.buckets[0].avgDurationMs").value(200));
    }

    @Test
    void historyUsesStableSignedCursorWithOriginalDefaultWindow() throws Exception {
        UUID monitor = monitor(owner, true, null);
        UUID otherMonitor = monitor(owner, true, null);
        UUID foreignMonitor = monitor(foreignOwner, true, null);
        String route = history(monitor);
        Instant tied = AS_OF.minusSeconds(20);
        UUID a = check(monitor, tied, 95, "UP", 204, null);
        UUID b = check(monitor, tied, 95, "UP", 204, null);
        List<String> ids = List.of(a.toString(), b.toString()).stream().sorted(java.util.Comparator.reverseOrder()).toList();
        Instant firstWindowStart = AS_OF.minus(Duration.ofDays(1));
        UUID oldest = check(monitor, firstWindowStart, 130, "DOWN", null, "TIMEOUT");
        check(monitor, firstWindowStart.minusSeconds(1), 2, "UP", 204, null);
        check(monitor, AS_OF, 2, "UP", 204, null);

        JsonNode first = body(request(get(route).param("limit", "1"), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].id").value(ids.getFirst())));
        String cursor = first.path("nextCursor").asText();
        assertThat(cursor).isNotBlank();
        request(range(route, firstWindowStart.plusSeconds(1), AS_OF).param("cursor", cursor), ownerToken)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        request(get(history(otherMonitor)).param("cursor", cursor), ownerToken).andExpect(status().isBadRequest());
        request(get(history(foreignMonitor)).param("cursor", cursor), foreignToken).andExpect(status().isBadRequest());
        request(get(route).param("cursor", (cursor.startsWith("A") ? "B" : "A") + cursor.substring(1)), ownerToken)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        db.update("delete from check_result where id=?", UUID.fromString(ids.getFirst()));
        now.set(AS_OF.plusSeconds(3600));
        request(get(route).param("cursor", cursor), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.items[0].id").value(ids.getLast()))
                .andExpect(jsonPath("$.items[1].id").value(oldest.toString()))
                .andExpect(jsonPath("$.items[1].outcome").value("DOWN"))
                .andExpect(jsonPath("$.items[1].statusCode").value(nullValue()))
                .andExpect(jsonPath("$.items[1].failureReason").value("TIMEOUT"))
                .andExpect(jsonPath("$.items[1].monitor").doesNotExist())
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
    }

    @Test
    void authenticatesAllEndpointsAndConcealsCrossOwnerAndMissingMonitors() throws Exception {
        UUID monitor = monitor(owner, true, "UP");
        check(monitor, START, 3, "UP", 204, null);
        for (String route : List.of(history(monitor), analytics(monitor), DASHBOARD)) {
            mvc.perform(get(route)).andExpect(status().isUnauthorized());
        }
        for (UUID id : List.of(monitor, UUID.randomUUID())) {
            for (String route : List.of(history(id), analytics(id))) {
                request(get(route).param("ownerId", owner.toString()), foreignToken)
                        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            }
        }
        request(get(DASHBOARD).param("ownerId", owner.toString()), foreignToken)
                .andExpect(status().isOk()).andExpect(jsonPath("$.analytics.totalChecks").value(0));
    }

    @ParameterizedTest
    @CsvSource(value = {
            "2026-01-01T00:00:00Z,,to",
            ",2026-01-01T00:00:00Z,to",
            "2026-01-03T00:00:00Z,2026-01-02T00:00:00Z,to",
            "2026-01-01T00:00:00Z,2026-01-31T00:00:00.000000001Z,to",
            "invalid,2026-01-02T00:00:00Z,from"
    })
    void rejectsInvalidWindows(String from, String to, String field) throws Exception {
        var request = get(DASHBOARD);
        if (from != null) request.param("from", from);
        if (to != null) request.param("to", to);
        request(request, ownerToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors." + field).isString());
    }

    private UUID user() {
        UUID id = UUID.randomUUID();
        db.update("insert into app_user (id,email,password_hash) values (?,?,?)",
                id, id + "@example.org", "reporting-fixture");
        return id;
    }

    private UUID monitor(UUID user, boolean enabled, String outcome) {
        UUID id = UUID.randomUUID();
        db.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,enabled,next_due_at,latest_outcome,last_checked_at)
                values (?,?,'Report fixture','https://example.org',60,204,?,?,?,?)
                """, id, user, enabled, enabled ? utc(AS_OF) : null, outcome, outcome == null ? null : utc(AS_OF));
        return id;
    }

    private UUID check(UUID monitor, Instant completed, long duration, String outcome, Integer status, String reason) {
        UUID id = UUID.randomUUID();
        db.update("""
                insert into check_result (id,monitor_id,started_at,completed_at,duration_ms,outcome,status_code,failure_reason,
                                          expected_status,target_url)
                values (?,?,?,?,?,?,?,?,204,'https://example.org')
                """, id, monitor, utc(completed.minusMillis(duration)), utc(completed), duration, outcome, status, reason);
        return id;
    }

    private void incident(UUID monitor, Instant opened, Instant recovered) {
        db.update("""
                insert into incident (id,monitor_id,opened_at,recovered_at,opening_reason) values (?,?,?,?,'TIMEOUT')
                """, UUID.randomUUID(), monitor, utc(opened), recovered == null ? null : utc(recovered));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static MockHttpServletRequestBuilder range(String path, Instant from, Instant to) {
        return get(path).param("from", from.toString()).param("to", to.toString());
    }

    private ResultActions request(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static String history(UUID monitor) {
        return "/api/v1/monitors/" + monitor + "/checks";
    }

    private static String analytics(UUID monitor) {
        return "/api/v1/monitors/" + monitor + "/analytics";
    }
}
