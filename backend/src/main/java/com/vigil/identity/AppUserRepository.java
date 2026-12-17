package com.vigil.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

public interface AppUserRepository extends Repository<AppUser, UUID> {
    <S extends AppUser> S save(S entity);

    Optional<AppUser> findByEmail(String normalizedEmail);

    Optional<AppUser> findById(UUID id);

    @Transactional
    @Modifying
    @Query(value = """
            insert into app_user (id, email, password_hash) values (:id, :email, :passwordHash)
            on conflict (email) do nothing
            """, nativeQuery = true)
    int insertIfEmailAvailable(UUID id, String email, String passwordHash);
}
