package com.vigil;

import com.vigil.identity.AppUserRepository;
import com.vigil.checking.CheckResultRepository;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.incidents.IncidentRepository;
import com.vigil.monitors.MonitorRepository;
import com.vigil.notifications.NotificationEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class HealthEndpointTests extends SecurityTestSupport {
    @MockitoBean
    private AppUserRepository users;

    @MockitoBean
    private MonitorRepository monitors;

    @MockitoBean
    private CheckResultRepository results;

    @MockitoBean
    private IncidentRepository incidents;

    @MockitoBean
    private NotificationEventRepository events;

    private final MockMvc mvc;

    @Autowired
    HealthEndpointTests(MockMvc mvc) {
        this.mvc = mvc;
    }

    @Test
    void applicationHealthReportsNameAndStatus() throws Exception {
        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"application":"VIGIL","status":"UP"}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void actuatorExposesOnlyTheAggregateStatus() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"status":"UP"}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void reachableDatabaseReportsOnlyStatus() throws Exception {
        mvc.perform(get("/api/v1/health/db"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"status":"UP"}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void environmentEndpointIsUnpublished() throws Exception {
        mvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
    }
}
