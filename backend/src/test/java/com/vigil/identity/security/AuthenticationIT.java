package com.vigil.identity.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.monitors.MonitorRepository;
import com.vigil.monitors.api.MonitorResponse;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"vigil.security.jwt-expiration-seconds=120",
        "vigil.security.cors-allowed-origin=https://ui.example.org"})
@AutoConfigureMockMvc
@Import(AuthenticationIT.OwnershipProbe.class)
class AuthenticationIT extends SecurityTestSupport {
    private static final String PASSWORD = "test-credential-" + "é".repeat(70);

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate sql;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JwtEncoder encoder;

    @Test
    void registersAuthenticatesAndReadsOnlyThePrincipalProfile() throws Exception {
        String email = email();
        UUID id = register(email);
        String hash = sql.queryForObject("select password_hash from app_user where id=?", String.class, id);
        assertThat(hash).startsWith("$2a$12$").doesNotContain(PASSWORD);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThat(passwords.matches(PASSWORD + "x", hash)).isFalse();

        String token = login(email);
        UUID other = register(email());
        mvc.perform(get("/api/v1/me").param("ownerId", other.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().json(json.writeValueAsString(Map.of("id", id, "email", email)),
                        org.springframework.test.json.JsonCompareMode.STRICT))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
    }

    @Test
    void concurrentDuplicateRegistrationHasExactlyOneWinner() throws Exception {
        String email = email();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> submitRegistration(email, ready, start));
            var second = executor.submit(() -> submitRegistration(" " + email.toUpperCase(Locale.ROOT) + " ", ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 409);
        }
        assertThat(sql.queryForObject("select count(*) from app_user where email=?", Long.class, email)).isEqualTo(1);
        credentials("/api/v1/auth/register", email, PASSWORD)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void wrongPasswordAndUnknownEmailHaveIdenticalResponses() throws Exception {
        String email = email();
        register(email);
        var wrong = credentials("/api/v1/auth/login", email, PASSWORD + "x");
        var missing = credentials("/api/v1/auth/login", email(), PASSWORD);
        verifyUnauthorized(wrong);
        verifyUnauthorized(missing);
        assertThat(wrong.andReturn().getResponse().getContentAsString())
                .isEqualTo(missing.andReturn().getResponse().getContentAsString());
    }

    @Test
    void missingMalformedAndTamperedTokensAreRejected() throws Exception {
        verifyUnauthorized(mvc.perform(get("/api/v1/me")));
        verifyUnauthorized(profile("invalid"));
        String token = signed("valid");
        int index = token.lastIndexOf('.') + 1;
        String tampered = token.substring(0, index) + (token.charAt(index) == 'A' ? 'B' : 'A') + token.substring(index + 1);
        verifyUnauthorized(profile(tampered));
    }

    @ParameterizedTest
    @ValueSource(strings = {"expired", "no-expiry", "no-issued-at", "bad-issuer", "bad-audience", "bad-subject", "wrong-key"})
    void validatesSignatureAndRequiredClaims(String variant) throws Exception {
        verifyUnauthorized(profile(signed(variant)));
    }

    @Test
    void validTokenWithoutScopeReturnsProblem403() throws Exception {
        profile(signed("no-scope")).andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void bearerSubjectIsUsedForOwnershipEvenWhenOwnerIdIsSupplied() throws Exception {
        String owner = email();
        UUID ownerId = register(owner);
        String foreign = email();
        register(foreign);
        UUID monitorId = UUID.randomUUID();
        sql.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,next_due_at)
                values (?,?,'Fixture','https://example.org',60,200,current_timestamp)
                """, monitorId, ownerId);
        String uri = "/ownership-test/" + monitorId;
        mvc.perform(get(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + login(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(monitorId.toString()));
        mvc.perform(get(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + login(foreign))
                        .param("ownerId", ownerId.toString()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void corsAllowsOnlyTheConfiguredOriginWithoutCookies() throws Exception {
        mvc.perform(options("/api/v1/me").header(HttpHeaders.ORIGIN, "https://ui.example.org")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://ui.example.org"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
        mvc.perform(options("/api/v1/me").header(HttpHeaders.ORIGIN, "https://untrusted.example.org")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    private int submitRegistration(String email, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The concurrent registration did not start.");
        }
        return credentials("/api/v1/auth/register", email, PASSWORD).andReturn().getResponse().getStatus();
    }

    private static String email() {
        return UUID.randomUUID() + "@example.org";
    }

    private UUID register(String email) throws Exception {
        var result = credentials("/api/v1/auth/register", email, PASSWORD).andExpect(status().isCreated()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsByteArray());
        assertThat(body.size()).isEqualTo(2);
        assertThat(body.get("email").asText()).isEqualTo(email);
        return UUID.fromString(body.get("id").asText());
    }

    private String login(String email) throws Exception {
        var result = credentials("/api/v1/auth/login", email, PASSWORD).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.expiresIn").value(120)).andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsByteArray());
        assertThat(body.size()).isEqualTo(3);
        return body.get("accessToken").asText();
    }

    private ResultActions credentials(String route, String email, String password) throws Exception {
        return mvc.perform(post(route).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", email, "password", password))));
    }

    private ResultActions profile(String token) throws Exception {
        return mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static void verifyUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized()).andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED")).andExpect(jsonPath("$.trace").doesNotExist());
    }

    private String signed(String variant) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer("bad-issuer".equals(variant) ? "urn:vigil:wrong" : JwtConfiguration.ISSUER)
                .audience(List.of("bad-audience".equals(variant) ? "another-api" : JwtConfiguration.AUDIENCE))
                .subject("bad-subject".equals(variant) ? "bad-id" : UUID.randomUUID().toString());
        if (!"no-issued-at".equals(variant)) claims.issuedAt(now.minusSeconds(100));
        if (!"no-expiry".equals(variant)) claims.expiresAt(now.plusSeconds("expired".equals(variant) ? -1 : 60));
        if (!"no-scope".equals(variant)) claims.claim("scope", JwtConfiguration.SCOPE);
        var signer = "wrong-key".equals(variant) ? new JwtConfiguration().jwtEncoder(
                new JwtConfiguration().jwtSigningKey(generateKey())) : encoder;
        return signer.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
    }

    @TestComponent
    @RestController
    static class OwnershipProbe {
        private final MonitorRepository monitors;

        OwnershipProbe(MonitorRepository monitors) {
            this.monitors = monitors;
        }

        @GetMapping("/ownership-test/{id}")
        MonitorResponse find(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal) {
            return monitors.findByIdAndOwner_Id(id, CurrentUser.from(principal).id())
                    .map(MonitorResponse::from).orElseThrow(ResourceNotFoundException::new);
        }
    }
}
