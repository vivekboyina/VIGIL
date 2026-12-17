package com.vigil.incidents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.identity.security.JwtTokens;
import com.vigil.identity.security.SecurityTestSupport;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class IncidentApiIT extends SecurityTestSupport {
    private static final Instant NOW = Instant.parse("2026-01-03T12:00:00Z");
    private static final String ACTIVE = "/api/v1/incidents/active";
    @Autowired private JdbcTemplate db;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtTokens tokens;
    @MockitoBean private Clock clock;
    private UUID owner;
    private UUID other;
    private String token;
    private String foreignToken;

    @BeforeEach
    void fixtures() {
        when(clock.instant()).thenReturn(NOW);
        owner = user();
        other = user();
        token = tokens.issue(owner);
        foreignToken = tokens.issue(other);
    }

    @AfterEach
    void cleanUp() {
        db.update("delete from app_user where id in (?,?)", owner, other);
    }

    @Test
    void historyShowsOpenedRecoveredAndElapsedDurationWithoutInternalFields() throws Exception {
        UUID monitor = monitor(owner);
        Instant opened = NOW.minusSeconds(120);
        UUID recovered = incident(monitor, opened, opened.plusMillis(10050));
        UUID active = incident(monitor, NOW.minusSeconds(30), null);
        request(get(history(monitor)), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(active.toString()))
                .andExpect(jsonPath("$.items[0].monitorId").value(monitor.toString()))
                .andExpect(jsonPath("$.items[0].recoveredAt").value(nullValue()))
                .andExpect(jsonPath("$.items[0].durationMs").value(30000))
                .andExpect(jsonPath("$.items[1].id").value(recovered.toString()))
                .andExpect(jsonPath("$.items[1].openedAt").value(opened.toString()))
                .andExpect(jsonPath("$.items[1].recoveredAt").value(opened.plusMillis(10050).toString()))
                .andExpect(jsonPath("$.items[1].durationMs").value(10050))
                .andExpect(jsonPath("$.items[1].openingReason").value("TIMEOUT"))
                .andExpect(jsonPath("$.items[1].ownerId").doesNotExist())
                .andExpect(jsonPath("$.items[1].recipient").doesNotExist())
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
    }

    @Test
    void historyUsesKeysetOrderingAndBindsCursorToMonitor() throws Exception {
        UUID monitor = monitor(owner);
        UUID sibling = monitor(owner);
        Instant tied = NOW.minusSeconds(60);
        UUID first = incident(monitor, tied, tied.plusSeconds(1));
        UUID second = incident(monitor, tied, tied.plusSeconds(2));
        UUID older = incident(monitor, tied.minusSeconds(30), tied.minusSeconds(20));
        List<String> ordered = descending(first, second);
        JsonNode page = body(request(get(history(monitor)).param("limit", "1"), token)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(ordered.getFirst())));
        String cursor = page.path("nextCursor").asText();
        assertThat(cursor).isNotBlank();
        request(get(history(sibling)).param("cursor", cursor), token).andExpect(status().isBadRequest());
        request(get(ACTIVE).param("cursor", cursor), token).andExpect(status().isBadRequest());
        db.update("delete from incident where id=?", UUID.fromString(ordered.getFirst()));
        request(get(history(monitor)).param("cursor", cursor), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(ordered.getLast()))
                .andExpect(jsonPath("$.items[1].id").value(older.toString()))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
    }

    @Test
    void listsActiveIncidentsOnlyForCallerIncludingPausedMonitors() throws Exception {
        UUID firstMonitor = monitor(owner);
        UUID secondMonitor = monitor(owner);
        UUID foreignMonitor = monitor(other);
        Instant tied = NOW.minusSeconds(30);
        UUID first = incident(firstMonitor, tied, null);
        UUID second = incident(secondMonitor, tied, null);
        incident(firstMonitor, NOW.minusSeconds(65), NOW.minusSeconds(50));
        UUID foreign = incident(foreignMonitor, NOW.minusSeconds(5), null);
        List<String> ordered = descending(first, second);

        JsonNode page = body(request(get(ACTIVE).param("limit", "1"), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(ordered.getFirst())));
        String cursor = page.path("nextCursor").asText();
        assertThat(cursor).isNotBlank();
        request(get(ACTIVE).param("cursor", cursor), foreignToken).andExpect(status().isBadRequest());
        request(get(ACTIVE).param("cursor", (cursor.startsWith("A") ? "B" : "A") + cursor.substring(1)), token)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        UUID lastMonitor = ordered.getLast().equals(first.toString()) ? firstMonitor : secondMonitor;
        request(get(ACTIVE).param("cursor", cursor), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(ordered.getLast()))
                .andExpect(jsonPath("$.items[0].monitorId").value(lastMonitor.toString()))
                .andExpect(jsonPath("$.items[0].recoveredAt").value(nullValue()))
                .andExpect(jsonPath("$.items[0].durationMs").value(30000))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        request(get(ACTIVE).param("ownerId", owner.toString()), foreignToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(foreign.toString()));
    }

    @Test
    void requiresAuthenticationAndConcealsForeignOrMissingMonitors() throws Exception {
        UUID monitor = monitor(owner);
        mvc.perform(get(ACTIVE)).andExpect(status().isUnauthorized());
        mvc.perform(get(history(monitor))).andExpect(status().isUnauthorized());
        for (UUID id : List.of(monitor, UUID.randomUUID())) {
            request(get(history(id)).param("ownerId", owner.toString()), foreignToken)
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        request(get(history(monitor)), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.nextCursor").value(nullValue()));
        request(get(ACTIVE).param("limit", "101"), token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.limit").isString());
    }

    private UUID user() {
        UUID id = UUID.randomUUID();
        db.update("insert into app_user (id,email,password_hash) values (?,?,?)",
                id, id + "@example.org", "incident-api-fixture");
        return id;
    }

    private UUID monitor(UUID user) {
        UUID id = UUID.randomUUID();
        db.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,enabled)
                values (?,?,'Fixture','https://example.org',60,204,false)
                """, id, user);
        return id;
    }

    private UUID incident(UUID monitor, Instant opened, Instant recovered) {
        UUID id = UUID.randomUUID();
        db.update("insert into incident (id,monitor_id,opened_at,recovered_at,opening_reason) values (?,?,?,?,'TIMEOUT')",
                id, monitor, opened.atOffset(ZoneOffset.UTC), recovered == null ? null : recovered.atOffset(ZoneOffset.UTC));
        return id;
    }

    private ResultActions request(MockHttpServletRequestBuilder path, String accessToken) throws Exception {
        return mvc.perform(path.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static List<String> descending(UUID a, UUID b) {
        return List.of(a.toString(), b.toString()).stream().sorted(java.util.Comparator.reverseOrder()).toList();
    }

    private static String history(UUID monitor) {
        return "/api/v1/monitors/" + monitor + "/incidents";
    }
}
