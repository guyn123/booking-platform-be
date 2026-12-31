package com.example.booking.notification.repository;

import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface EmailOutboxRepository extends JpaRepository<EmailOutbox, UUID> {

    @Query("""
            SELECT e FROM EmailOutbox e
            WHERE e.status = :status
              AND e.nextAttemptAt <= :now
            ORDER BY e.createdAt ASC
            """)
    List<EmailOutbox> findDueByStatus(
            @Param("status") EmailStatus status,
            @Param("now") Instant now,
            Pageable pageable
    );

    List<EmailOutbox> findAllByToEmailIgnoreCaseOrderByCreatedAtDesc(String toEmail);
}
