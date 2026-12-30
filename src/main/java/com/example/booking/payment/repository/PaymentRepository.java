package com.example.booking.payment.repository;

import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    List<Payment> findAllByBookingIdOrderByCreatedAtDesc(UUID bookingId);

    List<Payment> findAllByBookingIdAndTenantIdOrderByCreatedAtDesc(UUID bookingId, UUID tenantId);

    Optional<Payment> findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
            UUID bookingId,
            PaymentKind kind,
            PaymentMethod method,
            PaymentStatus status
    );

    Optional<Payment> findByMethodAndProviderTxnRef(PaymentMethod method, String providerTxnRef);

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
