package com.vigil;

import com.vigil.health.api.HealthController;
import com.vigil.identity.security.JwtConfiguration;
import com.vigil.identity.security.SecurityConfiguration;
import com.vigil.identity.security.SecurityTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({SecurityConfiguration.class, JwtConfiguration.class})
class DatabaseHealthFailureTests extends SecurityTestSupport {
    @MockitoBean
    private HealthEndpoint health;

    @Test
    void unavailableDatabaseReturns503WithoutDetails(@Autowired MockMvc mvc) throws Exception {
        when(health.healthForPath("db")).thenReturn(Health.down()
                .withDetail("database", "private connection details").build());
        mvc.perform(get("/api/v1/health/db"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("""
                        {"status":"DOWN"}
                        """, JsonCompareMode.STRICT));
    }
}
