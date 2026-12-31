package com.example.booking.payment.repository;

import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    List<Payment> findAllByBookingIdOrderByCreatedAtDesc(UUID bookingId);

    List<Payment> findAllByBookingIdAndTenantIdOrderByCreatedAtDesc(UUID bookingId, UUID tenantId);

    List<Payment> findAllByBookingIdInAndStatus(Collection<UUID> bookingIds, PaymentStatus status);

    Optional<Payment> findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
            UUID bookingId,
            PaymentKind kind,
            PaymentMethod method,
            PaymentStatus status
    );

    Optional<Payment> findByMethodAndProviderTxnRef(PaymentMethod method, String providerTxnRef);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id AND p.tenantId = :tenantId")
    Optional<Payment> findByIdAndTenantIdForUpdate(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.method = :method AND p.providerTxnRef = :providerTxnRef")
    Optional<Payment> findByMethodAndProviderTxnRefForUpdate(
            @Param("method") PaymentMethod method,
            @Param("providerTxnRef") String providerTxnRef
    );

    boolean existsByMethodAndProviderTxnRef(PaymentMethod method, String providerTxnRef);

    @Query("""
            SELECT COALESCE(SUM(
                CASE
                    WHEN p.kind = com.example.booking.payment.entity.enums.PaymentKind.REFUND THEN -p.amount
                    ELSE p.amount
                END
            ), 0)
            FROM Payment p
            WHERE p.bookingId = :bookingId
              AND p.status = com.example.booking.payment.entity.enums.PaymentStatus.SUCCEEDED
            """)
    long sumNetPaidByBookingId(@Param("bookingId") UUID bookingId);
}
