package com.example.booking.audit.repository;

import com.example.booking.audit.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {

    List<AuditLog> findTop20ByTenantIdOrderByCreatedAtDescIdDesc(UUID tenantId);

    long countByCreatedAtGreaterThanEqual(Instant since);

    @Query("SELECT DISTINCT a.action FROM AuditLog a ORDER BY a.action ASC")
    List<String> findDistinctActions();

    @Query("SELECT DISTINCT a.targetType FROM AuditLog a WHERE a.targetType IS NOT NULL ORDER BY a.targetType ASC")
    List<String> findDistinctTargetTypes();

    Page<AuditLog> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
