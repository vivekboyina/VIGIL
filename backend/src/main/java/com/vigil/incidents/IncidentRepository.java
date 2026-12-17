package com.vigil.incidents;

import com.vigil.checking.FailureReason;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface IncidentRepository extends Repository<Incident, UUID> {
    String ACTIVE = """
            select i.id as id, i.monitor.id as monitorId, i.openedAt as openedAt, i.openingReason as openingReason
            from Incident i where i.monitor.owner.id = :ownerId and i.recoveredAt is null
            """;
    String ORDER = " order by i.openedAt desc, i.id desc";

    <S extends Incident> S save(S entity);

    Slice<Incident> findByMonitor_IdAndMonitor_Owner_IdOrderByOpenedAtDescIdDesc(
            UUID monitorId, UUID ownerId, Pageable pageable);

    Optional<Incident> findByMonitor_IdAndMonitor_Owner_IdAndRecoveredAtIsNull(UUID monitorId, UUID ownerId);

    @Query(value = """
            select i.* from incident i join monitor m on m.id = i.monitor_id
            where i.monitor_id = :monitorId and m.owner_id = :ownerId
              and (i.opened_at, i.id) < (:before, :beforeId)
            order by i.opened_at desc, i.id desc
            """, nativeQuery = true)
    Slice<Incident> findOwnedHistoryBefore(UUID monitorId, UUID ownerId, Instant before, UUID beforeId, Pageable pageable);

    @Query(ACTIVE + ORDER)
    Slice<ActiveIncident> findOwnedActive(UUID ownerId, Pageable pageable);

    @Query(ACTIVE + " and (i.openedAt, i.id) < (:before, :beforeId)" + ORDER)
    Slice<ActiveIncident> findOwnedActiveBefore(UUID ownerId, Instant before, UUID beforeId, Pageable pageable);

    interface ActiveIncident {
        UUID getId();
        UUID getMonitorId();
        Instant getOpenedAt();
        FailureReason getOpeningReason();
    }
}
