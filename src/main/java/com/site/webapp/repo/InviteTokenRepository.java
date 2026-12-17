package com.site.webapp.repo;

import com.site.webapp.models.InviteToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDateTime;
import java.util.Optional;

public interface InviteTokenRepository extends JpaRepository<InviteToken, Long> {

    Optional<InviteToken> findByToken(String token);

    Optional<InviteToken> findFirstByEmailIgnoreCaseAndUsedAtIsNullAndExpiresAtAfterOrderByIdDesc(
            String email, LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select invite from InviteToken invite where invite.token = :token")
    Optional<InviteToken> findByTokenForUpdate(@Param("token") String token);

    int deleteAllByExpiresAtBeforeAndUsedAtIsNull(LocalDateTime now);

    boolean existsByEmail(String email);
}
