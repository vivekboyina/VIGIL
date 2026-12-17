package com.vigil.notifications;

import com.vigil.incidents.Incident;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class NotificationOutbox {
    private final NotificationEventRepository events;

    NotificationOutbox(NotificationEventRepository events) {
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(Incident incident, NotificationKind kind, String recipient, Instant availableAt) {
        events.save(new NotificationEvent(incident, kind, recipient, availableAt));
    }
}
