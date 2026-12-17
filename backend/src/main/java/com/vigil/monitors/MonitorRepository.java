package com.vigil.monitors;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

public interface MonitorRepository extends Repository<Monitor, UUID> {
    <S extends Monitor> S save(S entity);

    void flush();

    @Query(value = "select clock_timestamp()", nativeQuery = true)
    Instant databaseNow();

    @Query(value = """
            select *
            from monitor
            where enabled and next_due_at <= :now
                and (claim_expires_at is null or claim_expires_at <= :now)
            order by next_due_at, id
            limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<Monitor> lockNextDue(Instant now);

    @Query(value = """
            select count(*) from (
                select 1 from monitor
                where enabled and next_due_at <= :now
                    and (claim_expires_at is null or claim_expires_at <= :now)
                limit :limit
            ) as ready
            """, nativeQuery = true)
    int countDueUpTo(Instant now, int limit);

    Optional<Monitor> findByIdAndOwner_Id(UUID id, UUID ownerId);

    boolean existsByIdAndOwner_Id(UUID id, UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Monitor m where m.id = :id and m.owner.id = :ownerId")
    Optional<Monitor> lockOwned(UUID id, UUID ownerId);

    Slice<Monitor> findByOwner_IdOrderByCreatedAtDescIdDesc(UUID ownerId, Pageable pageable);

    @Query("""
            select m from Monitor m
            where m.owner.id = :ownerId
                and (m.createdAt < :createdAt or (m.createdAt = :createdAt and m.id < :id))
            order by m.createdAt desc, m.id desc
            """)
    Slice<Monitor> findOwnedAfter(UUID ownerId, Instant createdAt, UUID id, Pageable pageable);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Monitor m where m.id = :id and m.owner.id = :ownerId")
    int deleteOwned(UUID id, UUID ownerId);
}
