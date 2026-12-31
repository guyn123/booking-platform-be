package com.example.booking.tenant.repository;

import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Tenant t WHERE t.id = :id")
    Optional<Tenant> findByIdForUpdate(@Param("id") UUID id);

    List<Tenant> findAllByOrderByCreatedAtDesc();

    long countByStatus(TenantStatus status);

    long countByPlanCode(String planCode);

    @Query("SELECT t.planCode, COUNT(t) FROM Tenant t GROUP BY t.planCode")
    List<Object[]> countGroupedByPlanCode();
}
