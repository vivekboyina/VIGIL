package com.vigil.monitors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.identity.security.JwtTokens;
import com.vigil.identity.security.SecurityTestSupport;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class MonitorManagementIT extends SecurityTestSupport {
    private static final String BASE = "/api/v1/monitors";
    private static final String VALID = """
            {"name":"  Status  ","url":"https://status.example.invalid/health","intervalSeconds":60,"expectedStatus":204}
            """;
    private static final Set<String> PUBLIC_FIELDS = Set.of("id", "name", "url", "intervalSeconds",
            "expectedStatus", "alertsEnabled", "enabled", "state", "lastCheckedAt", "createdAt", "updatedAt");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtTokens tokens;
    @Autowired private JdbcTemplate sql;

    private UUID owner;
    private UUID foreign;
    private String ownerToken;
    private String foreignToken;

    @BeforeEach
    void createAccounts() {
        owner = UUID.randomUUID();
        foreign = UUID.randomUUID();
        for (UUID id : List.of(owner, foreign)) {
            sql.update("insert into app_user (id, email, password_hash) values (?, ?, ?)",
                    id, id + "@example.org", "monitor-test-fixture");
        }
        ownerToken = tokens.issue(owner);
        foreignToken = tokens.issue(foreign);
    }

    @AfterEach
    void deleteAccounts() {
        sql.update("delete from app_user where id in (?, ?)", owner, foreign);
    }

    @Test
    void createsAndReadsOnlyThePublicMonitorFields() throws Exception {
        var result = perform(json(post(BASE), VALID), ownerToken).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Status"))
                .andExpect(jsonPath("$.state").value("UNKNOWN"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.alertsEnabled").value(false))
                .andExpect(jsonPath("$.lastCheckedAt").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();
        JsonNode monitor = json.readTree(result.getResponse().getContentAsByteArray());
        UUID id = UUID.fromString(monitor.path("id").asText());
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(BASE + "/" + id);
        var names = new HashSet<String>();
        monitor.fieldNames().forEachRemaining(names::add);
        assertThat(names).isEqualTo(PUBLIC_FIELDS);
        assertThat(Instant.parse(monitor.path("createdAt").asText())).isNotNull();
        assertThat(Instant.parse(monitor.path("updatedAt").asText())).isNotNull();
        assertThat(sql.queryForObject("select owner_id from monitor where id=?", UUID.class, id)).isEqualTo(owner);
        assertThat(sql.queryForObject("select next_due_at <= clock_timestamp() from monitor where id=?", Boolean.class, id))
                .isTrue();
        perform(get(BASE + "/" + id).param("ownerId", foreign.toString()), ownerToken)
                .andExpect(status().isOk())
                .andExpect(content().json(monitor.toString(), org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void patchPreservesOmittedFieldsAndReleasesClaimOnlyForAnEffectiveEdit() throws Exception {
        UUID id = create();
        UUID claim = setClaim(id);
        String path = BASE + "/" + id;
        JsonNode before = body(perform(get(path), ownerToken).andExpect(status().isOk()));
        perform(json(patch(path), "{\"name\":\"  Status  \"}"), ownerToken)
                .andExpect(status().isOk())
                .andExpect(content().json(before.toString(), org.springframework.test.json.JsonCompareMode.STRICT));
        assertThat(sql.queryForObject("select claim_token from monitor where id=?", UUID.class, id)).isEqualTo(claim);

        perform(json(patch(path), """
                        {"name":"Renamed","intervalSeconds":86400,"expectedStatus":599,"alertsEnabled":true}
                        """), ownerToken)
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.url").value(before.path("url").asText()))
                .andExpect(jsonPath("$.intervalSeconds").value(86400))
                .andExpect(jsonPath("$.expectedStatus").value(599)).andExpect(jsonPath("$.alertsEnabled").value(true));
        assertThat(sql.queryForObject("""
                select claim_token is null and claim_expires_at is null and next_due_at <= clock_timestamp()
                from monitor where id=?
                """, Boolean.class, id)).isTrue();
        perform(json(patch(path), "{\"alertsEnabled\":false}"), ownerToken)
                .andExpect(status().isOk()).andExpect(jsonPath("$.alertsEnabled").value(false));
    }

    @Test
    void pauseAndResumeAreIdempotentAndPreservePreviousHealth() throws Exception {
        UUID id = create();
        String path = BASE + "/" + id;
        sql.update("update monitor set latest_outcome='DOWN', last_checked_at=current_timestamp where id=?", id);
        setClaim(id);
        JsonNode paused = body(perform(put(path + "/pause"), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("PAUSED")).andExpect(jsonPath("$.enabled").value(false)));
        perform(put(path + "/pause"), ownerToken).andExpect(status().isOk())
                .andExpect(content().json(paused.toString(), org.springframework.test.json.JsonCompareMode.STRICT));
        perform(json(patch(path), "{\"intervalSeconds\":120}"), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("PAUSED"));
        assertThat(sql.queryForObject("""
                select next_due_at is null and claim_token is null and claim_expires_at is null
                from monitor where id=?
                """, Boolean.class, id)).isTrue();

        JsonNode resumed = body(perform(put(path + "/resume"), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("DOWN")).andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.lastCheckedAt").value(paused.path("lastCheckedAt").asText())));
        assertThat(sql.queryForObject("select next_due_at <= clock_timestamp() from monitor where id=?", Boolean.class, id))
                .isTrue();
        UUID claim = setClaim(id);
        perform(put(path + "/resume"), ownerToken).andExpect(status().isOk())
                .andExpect(content().json(resumed.toString(), org.springframework.test.json.JsonCompareMode.STRICT));
        assertThat(sql.queryForObject("select claim_token from monitor where id=?", UUID.class, id)).isEqualTo(claim);
    }

    @Test
    void deleteReturnsNoContentAndCascadesThroughHistory() throws Exception {
        UUID id = create();
        UUID incident = UUID.randomUUID();
        sql.update("""
                insert into check_result (id,monitor_id,started_at,completed_at,duration_ms,outcome,status_code,expected_status,target_url)
                values (?,?,current_timestamp,current_timestamp,0,'UP',204,204,'https://example.org')
                """, UUID.randomUUID(), id);
        sql.update("insert into incident (id,monitor_id,opened_at,opening_reason) values (?,?,current_timestamp,'TIMEOUT')",
                incident, id);
        sql.update("""
                insert into notification_event (id,incident_id,kind,recipient,state,available_at)
                values (?,?,'OPENED','fixture@example.org','PENDING',current_timestamp)
                """, UUID.randomUUID(), incident);
        perform(delete(BASE + "/" + id), ownerToken).andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(sql.queryForObject("select count(*) from check_result where monitor_id=?", Long.class, id)).isZero();
        assertThat(sql.queryForObject("select count(*) from incident where monitor_id=?", Long.class, id)).isZero();
        assertThat(sql.queryForObject("select count(*) from notification_event where incident_id=?", Long.class, incident)).isZero();
        perform(delete(BASE + "/" + id), ownerToken).andExpect(status().isNotFound());
    }

    @Test
    void cursorTraversesTiesEvenIfAnchorIsDeletedAndCannotBeForgedOrReusedByAnotherOwner() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> tied = List.of(first, second).stream().sorted((a, b) -> b.toString().compareTo(a.toString())).toList();
        UUID older = UUID.randomUUID();
        OffsetDateTime created = OffsetDateTime.parse("2026-01-02T03:04:05.123456Z");
        insert(first, owner, created);
        insert(second, owner, created);
        insert(older, owner, created.minusDays(1));
        insert(UUID.randomUUID(), foreign, created.plusDays(1));

        JsonNode page = body(perform(get(BASE).param("limit", "1").param("sort", "createdAt,asc"), ownerToken)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(tied.getFirst().toString()))
                .andExpect(jsonPath("$.items.length()").value(1)));
        String cursor = page.get("nextCursor").asText();
        String forged = (cursor.startsWith("A") ? "B" : "A") + cursor.substring(1);
        for (String invalid : List.of(forged, "malformed", cursor + "A")) {
            perform(get(BASE).param("cursor", invalid), ownerToken).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        perform(get(BASE).param("cursor", cursor), foreignToken).andExpect(status().isBadRequest());
        perform(delete(BASE + "/" + tied.getFirst()), ownerToken).andExpect(status().isNoContent());
        perform(get(BASE).param("limit", "2").param("cursor", cursor), ownerToken)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(tied.getLast().toString()))
                .andExpect(jsonPath("$.items[1].id").value(older.toString()))
                .andExpect(jsonPath("$.nextCursor").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void defaultsToTwentyFiveAndReturnsNullCursorForAnEmptyList() throws Exception {
        perform(get(BASE), ownerToken).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.nextCursor").value(org.hamcrest.Matchers.nullValue()));
        OffsetDateTime created = OffsetDateTime.parse("2026-01-02T03:04:05Z");
        for (int i = 0; i < 26; i++) {
            insert(UUID.randomUUID(), owner, created.plusSeconds(i));
        }
        perform(get(BASE), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(25)).andExpect(jsonPath("$.nextCursor").isString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "101", "not-an-integer"})
    void rejectsInvalidPageLimits(String limit) throws Exception {
        perform(get(BASE).param("limit", limit), ownerToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.limit").isString());
    }

    @Test
    void rejectsInvalidBodiesAndMalformedIds() throws Exception {
        perform(json(post(BASE), """
                {"name":"  ","url":"http://127.0.0.1","intervalSeconds":59,"expectedStatus":600}
                """), ownerToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.name").isString()).andExpect(jsonPath("$.fieldErrors.url").isString())
                .andExpect(jsonPath("$.fieldErrors.intervalSeconds").isString())
                .andExpect(jsonPath("$.fieldErrors.expectedStatus").isString());
        perform(json(post(BASE), VALID.replace("\"name\"", "\"ownerId\"")), ownerToken)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_JSON"));
        perform(get(BASE + "/invalid-uuid"), ownerToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.id").isString());
        String path = BASE + "/" + create();
        perform(json(patch(path), "{}"), ownerToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.body").isString());
        perform(json(patch(path), "{\"url\":\"file:///tmp/example\"}"), ownerToken).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.url").isString());
        perform(json(patch(path), "{\"expectedStatus\":null}"), ownerToken).andExpect(status().isBadRequest());
    }

    @Test
    void requiresAuthenticationAndConcealsForeignAndMissingMonitors() throws Exception {
        UUID id = create();
        String path = BASE + "/" + id;
        for (var action : List.of(get(BASE), json(post(BASE), VALID), get(path),
                json(patch(path), "{\"name\":\"New\"}"), put(path + "/pause"), put(path + "/resume"), delete(path))) {
            mvc.perform(action).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
        perform(get(BASE).param("ownerId", owner.toString()), foreignToken)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        for (UUID inaccessible : List.of(id, UUID.randomUUID())) {
            String target = BASE + "/" + inaccessible;
            for (var action : List.of(get(target), json(patch(target), "{\"name\":\"New\"}"),
                    put(target + "/pause"), put(target + "/resume"), delete(target))) {
                perform(action.param("ownerId", owner.toString()), foreignToken).andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
            }
        }
        perform(get(path), ownerToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Status")).andExpect(jsonPath("$.enabled").value(true));
    }

    private UUID create() throws Exception {
        return UUID.fromString(body(perform(json(post(BASE), VALID), ownerToken).andExpect(status().isCreated()))
                .path("id").asText());
    }

    private UUID setClaim(UUID monitor) {
        UUID claim = UUID.randomUUID();
        sql.update("""
                update monitor set next_due_at=clock_timestamp()+interval '1 hour',
                    claim_token=?,claim_expires_at=clock_timestamp()+interval '30 seconds' where id=?
                """, claim, monitor);
        return claim;
    }

    private void insert(UUID id, UUID user, OffsetDateTime created) {
        sql.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,created_at,next_due_at)
                values (?,?,'Fixture','https://example.org',60,204,?,current_timestamp)
                """, id, user, created);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String content) {
        return request.contentType(MediaType.APPLICATION_JSON).content(content);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }
}
