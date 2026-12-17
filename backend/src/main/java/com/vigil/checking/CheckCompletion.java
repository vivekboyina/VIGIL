package com.vigil.checking;

import com.vigil.incidents.IncidentTransitions;
import com.vigil.monitors.MonitorProbeClaims;
import com.vigil.monitors.MonitorProbeClaims.Lease;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CheckCompletion {
    private final MonitorProbeClaims claims;
    private final CheckResultRepository results;
    private final IncidentTransitions incidents;

    CheckCompletion(MonitorProbeClaims claims, CheckResultRepository results, IncidentTransitions incidents) {
        this.claims = claims;
        this.results = results;
        this.incidents = incidents;
    }

    @Transactional
    public Optional<UUID> accept(Lease lease, ProbeObservation observation) {
        return claims.complete(lease, observation.outcome()).map(accepted -> {
            CheckResult result = results.save(new CheckResult(accepted.monitor(), lease.startedAt(),
                    accepted.completedAt(), observation.durationMs(), observation.outcome(), observation.statusCode(),
                    observation.failureReason(), lease.expectedStatus(), lease.url()));
            incidents.onAcceptedCheck(result);
            return result.getId();
        });
    }
}
