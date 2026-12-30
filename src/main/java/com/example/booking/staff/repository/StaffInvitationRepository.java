package com.example.booking.staff.repository;

import com.example.booking.staff.entity.StaffInvitation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StaffInvitationRepository extends JpaRepository<StaffInvitation, UUID> {

    List<StaffInvitation> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    Optional<StaffInvitation> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<StaffInvitation> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StaffInvitation s WHERE s.tokenHash = :tokenHash")
    Optional<StaffInvitation> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Query("""
            SELECT COUNT(s) > 0 FROM StaffInvitation s
            WHERE s.tenantId = :tenantId
              AND LOWER(s.email) = LOWER(:email)
              AND s.acceptedAt IS NULL
              AND s.expiresAt > :now
            """)
    boolean existsActiveInvitation(
            @Param("tenantId") UUID tenantId,
            @Param("email") String email,
            @Param("now") Instant now
    );
}
