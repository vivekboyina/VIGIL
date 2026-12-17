package com.vigil.incidents.api;

import com.vigil.api.PageRequestDto;
import com.vigil.api.PageResponse;
import com.vigil.identity.security.CurrentUser;
import com.vigil.incidents.IncidentQueries;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class IncidentController {
    private final IncidentQueries incidents;

    public IncidentController(IncidentQueries incidents) {
        this.incidents = incidents;
    }

    @GetMapping("/monitors/{id}/incidents")
    PageResponse<IncidentResponse> history(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                                          @Valid @ModelAttribute PageRequestDto page) {
        return incidents.history(CurrentUser.from(principal), id, page);
    }

    @GetMapping("/incidents/active")
    PageResponse<IncidentResponse> active(@AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute PageRequestDto page) {
        return incidents.active(CurrentUser.from(principal), page);
    }
}
