package com.vigil.checking;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface CheckResultRepository extends Repository<CheckResult, UUID> {
    String OWNED_HISTORY_BEFORE = """
            select c.* from check_result c
            join monitor m on m.id = c.monitor_id
            where c.monitor_id = :monitorId and m.owner_id = :ownerId
                and c.completed_at >= :from and c.completed_at < :to
                and (c.completed_at, c.id) < (:before, :beforeId)
            order by c.completed_at desc, c.id desc
            """;

    <S extends CheckResult> S save(S entity);

    @Query("""
            select c from CheckResult c
            where c.monitor.id = :monitorId and c.monitor.owner.id = :ownerId
              and c.completedAt >= :from and c.completedAt < :to
            order by c.completedAt desc, c.id desc
            """)
    Slice<CheckResult> findOwnedHistory(
            UUID monitorId, UUID ownerId, Instant from, Instant to, Pageable pageable);

    @Query(value = OWNED_HISTORY_BEFORE, nativeQuery = true)
    Slice<CheckResult> findOwnedHistoryBefore(
            UUID monitorId, UUID ownerId, Instant from, Instant to, Instant before, UUID beforeId, Pageable pageable);
}
