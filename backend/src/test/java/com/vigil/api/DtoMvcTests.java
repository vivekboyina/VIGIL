package com.vigil.api;

import com.vigil.api.error.ConflictException;
import com.vigil.api.error.InvalidRequestException;
import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.identity.api.RegisterRequest;
import com.vigil.identity.security.JwtConfiguration;
import com.vigil.identity.security.JwtTokens;
import com.vigil.identity.security.SecurityConfiguration;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.monitors.api.CreateMonitorRequest;
import com.vigil.monitors.api.UpdateMonitorRequest;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.*;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DtoMvcTests.Probe.class)
@Import({DtoMvcTests.Probe.class, JsonInputConfiguration.class, SecurityConfiguration.class,
        JwtConfiguration.class, JwtTokens.class})
class DtoMvcTests extends SecurityTestSupport {
    private final MockMvc mvc;
    private final JwtTokens tokens;

    @Autowired
    DtoMvcTests(MockMvc mvc, JwtTokens tokens) {
        this.mvc = mvc;
        this.tokens = tokens;
    }

    private RequestPostProcessor bearer() {
        return request -> {
            request.addHeader("Authorization", "Bearer " + tokens.issue(UUID.randomUUID()));
            return request;
        };
    }

    @TestComponent
    @RestController
    @RequestMapping("/dto-test")
    static class Probe {
        @PostMapping("/register")
        String register(@Valid @RequestBody RegisterRequest request) {
            return request.email();
        }

        @PostMapping("/monitor")
        boolean create(@Valid @RequestBody CreateMonitorRequest request) {
            return request.getAlertsEnabled();
        }

        @PatchMapping("/monitor")
        Map<String, Boolean> update(@Valid @RequestBody UpdateMonitorRequest request) {
            return Map.of("alertsEnabled", request.getAlertsEnabled(), "nameOmitted", request.getName() == null);
        }

        @GetMapping("/failure/{kind}")
        void fail(@PathVariable String kind) {
            throw switch (kind) {
                case "invalid" -> new InvalidRequestException();
                case "missing" -> new ResourceNotFoundException();
                case "conflict" -> new ConflictException();
                case "unavailable" -> new DataAccessResourceFailureException("secret-marker");
                default -> new DataIntegrityViolationException("SQL SELECT password_hash FROM app_user secret-marker");
            };
        }
    }

    @Test
    void acceptsJsonAtTheBodySizeLimit() throws Exception {
        String json = "{\"email\":\"user@example.org\",\"password\":\"long-password\"}";
        String body = json + " ".repeat(JsonBodyLimit.MAX_BYTES - json.length());
        mvc.perform(post("/dto-test/register").with(bearer()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(content().string("user@example.org"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsJsonAboveTheBodyLimitIncludingWhenContentLengthIsAbsent(boolean declaredLength) throws Exception {
        String json = "{\"email\":\"user@example.org\",\"password\":\"credential-marker\"}";
        String body = json + " ".repeat(JsonBodyLimit.MAX_BYTES + 1 - json.length());
        var request = post("/dto-test/register").with(bearer()).contentType(MediaType.APPLICATION_JSON).content(body);
        if (declaredLength) {
            request.header(HttpHeaders.CONTENT_LENGTH, body.length());
        }
        mvc.perform(request)
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"))
                .andExpect(content().string(not(containsString("credential-marker"))));
    }

    @Test
    void registrationValidatesAndNeverEchoesRejectedValues() throws Exception {
        mvc.perform(post("/dto-test/register").with(bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  USER@EXAMPLE.ORG ","password":"long-password"}
                                """))
                .andExpect(status().isOk()).andExpect(content().string("user@example.org"));
        mvc.perform(post("/dto-test/register").with(bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"secret-marker","password":"short-value"}
                                """))
                .andExpect(status().isBadRequest()).andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.password").isString()).andExpect(jsonPath("$.fieldErrors.email").isString())
                .andExpect(content().string(not(containsString("secret-marker"))))
                .andExpect(content().string(not(containsString("short-value"))));
    }

    @Test
    void malformedJsonDoesNotEchoParserInput() throws Exception {
        mvc.perform(post("/dto-test/register").with(bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":secret-marker"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_JSON"))
                .andExpect(content().string(not(containsString("secret-marker"))));
    }

    @Test
    void omittedPreferenceDefaultsOnCreateAndFalseIsAnExplicitPatch() throws Exception {
        mvc.perform(post("/dto-test/monitor").with(bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"X","url":"https://example.org","intervalSeconds":60,"expectedStatus":200}
                                """)).andExpect(status().isOk()).andExpect(content().string("false"));
        mvc.perform(patch("/dto-test/monitor").with(bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alertsEnabled\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.nameOmitted").value(true)).andExpect(jsonPath("$.alertsEnabled").value(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":null}", "{\"alertsEnabled\":null}", "{\"intervalSeconds\":60.5}",
            "{\"intervalSeconds\":\"60\"}", "{\"name\":1234}", "{\"name\":true}", "{\"alertsEnabled\":1}",
            "{\"enabled\":false}", "{\"name\":\"X\",\"ownerId\":\"secret-marker\"}", "{\"name\":\"X\"} {}"})
    void rejectsInvalidPatch(String body) throws Exception {
        mvc.perform(patch("/dto-test/monitor").with(bearer()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400)).andExpect(content().string(not(containsString("secret-marker"))));
    }

    @ParameterizedTest
    @CsvSource({"invalid,400,INVALID_REQUEST", "missing,404,NOT_FOUND", "conflict,409,CONFLICT",
            "unexpected,500,INTERNAL_ERROR", "unavailable,503,SERVICE_UNAVAILABLE"})
    void exceptionMappingKeepsProblemSafe(String kind, int statusCode, String code) throws Exception {
        mvc.perform(get("/dto-test/failure/" + kind).with(bearer())).andExpect(status().is(statusCode))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank")).andExpect(jsonPath("$.status").value(statusCode))
                .andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.title").isString())
                .andExpect(jsonPath("$.detail").isString()).andExpect(jsonPath("$.fieldErrors").doesNotExist())
                .andExpect(jsonPath("$.trace").doesNotExist()).andExpect(content().string(not(containsString("SQL"))))
                .andExpect(content().string(not(containsString("secret-marker"))));
    }
}
