package com.vigil.incidents;

import com.vigil.checking.CheckOutcome;
import com.vigil.checking.CheckResult;
import com.vigil.monitors.Monitor;
import com.vigil.notifications.NotificationKind;
import com.vigil.notifications.NotificationOutbox;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentTransitions {
    private final IncidentRepository incidents;
    private final NotificationOutbox outbox;

    IncidentTransitions(IncidentRepository incidents, NotificationOutbox outbox) {
        this.incidents = incidents;
        this.outbox = outbox;
    }

    // The completion service has already consumed the lease under the monitor row lock.
    @Transactional(propagation = Propagation.MANDATORY)
    public void onAcceptedCheck(CheckResult check) {
        Monitor monitor = check.getMonitor();
        var open = incidents.findByMonitor_IdAndMonitor_Owner_IdAndRecoveredAtIsNull(
                monitor.getId(), monitor.getOwner().getId());
        if (check.getOutcome() == CheckOutcome.DOWN) {
            if (open.isEmpty()) {
                Incident incident = incidents.save(new Incident(monitor, check.getCompletedAt(), check.getFailureReason()));
                enqueueIfEnabled(monitor, incident, NotificationKind.OPENED, incident.getOpenedAt());
            }
        } else {
            open.ifPresent(incident -> {
                incident.recover(check.getCompletedAt());
                enqueueIfEnabled(monitor, incident, NotificationKind.RECOVERED, incident.getRecoveredAt());
            });
        }
    }

    private void enqueueIfEnabled(Monitor monitor, Incident incident, NotificationKind kind, Instant at) {
        if (monitor.isAlertsEnabled()) {
            outbox.enqueue(incident, kind, monitor.getOwner().getEmail(), at);
        }
    }
}
