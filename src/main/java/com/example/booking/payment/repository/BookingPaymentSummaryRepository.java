package com.example.booking.payment.repository;

import com.example.booking.payment.dto.BookingPaymentSummary;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.nio.ByteBuffer;
import java.util.*;

/**
 * Đọc số tiền thực thu ({@code net_paid}) và trạng thái thanh toán ({@code payment_status})
 * từ View {@code v_booking_payment} theo từng {@code booking_id} hoặc theo lô (tránh N+1).
 */
@Repository
public class BookingPaymentSummaryRepository {

    @PersistenceContext
    private EntityManager entityManager;

    public Optional<BookingPaymentSummary> findByBookingId(UUID bookingId) {
        if (bookingId == null) {
            return Optional.empty();
        }
        entityManager.flush();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT booking_id, net_paid, payment_status
                        FROM v_booking_payment
                        WHERE booking_id = :bookingId
                        """)
                .setParameter("bookingId", bookingId)
                .getResultList();

        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(mapRow(rows.get(0)));
    }

    public Map<UUID, BookingPaymentSummary> findByBookingIds(Collection<UUID> bookingIds) {
        if (bookingIds == null || bookingIds.isEmpty()) {
            return Map.of();
        }
        entityManager.flush();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT booking_id, net_paid, payment_status
                        FROM v_booking_payment
                        WHERE booking_id IN (:bookingIds)
                        """)
                .setParameter("bookingIds", bookingIds)
                .getResultList();

        Map<UUID, BookingPaymentSummary> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            BookingPaymentSummary summary = mapRow(row);
            result.put(summary.bookingId(), summary);
        }
        return result;
    }

    private static BookingPaymentSummary mapRow(Object[] row) {
        UUID bookingId = toUuid(row[0]);
        long netPaid = row[1] == null ? 0L : ((Number) row[1]).longValue();
        String status = row[2] == null ? "UNPAID" : row[2].toString().trim().toUpperCase(Locale.ROOT);
        return new BookingPaymentSummary(bookingId, netPaid, status);
    }

    private static UUID toUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof byte[] bytes && bytes.length == 16) {
            ByteBuffer bb = ByteBuffer.wrap(bytes);
            return new UUID(bb.getLong(), bb.getLong());
        }
        return UUID.fromString(String.valueOf(value));
    }
}
