package com.vigil.notifications;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface NotificationEventRepository extends Repository<NotificationEvent, UUID> {
    <S extends NotificationEvent> S save(S entity);

    Optional<NotificationEvent> findByIncident_IdAndIncident_Monitor_Owner_IdAndKind(
            UUID incidentId, UUID ownerId, NotificationKind kind);
}
