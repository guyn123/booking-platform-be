package com.example.booking.policy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(
        name = "booking_policy",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "booking_policy_venue_id_resource_type_id_key",
                        columnNames = {"venue_id", "resource_type_id"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BookingPolicy {

    public static final short DEFAULT_HOLD_MINUTES = 10;
    public static final int DEFAULT_MIN_ADVANCE_MINUTES = 0;
    public static final int DEFAULT_MAX_ADVANCE_DAYS = 30;
    public static final int DEFAULT_FREE_CANCEL_HOURS = 2;
    public static final short DEFAULT_DEPOSIT_PERCENT = 0;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "venue_id", nullable = false)
    private UUID venueId;

    @Column(name = "resource_type_id", nullable = false)
    private UUID resourceTypeId;

    @Column(name = "require_login", nullable = false)
    @Builder.Default
    private boolean requireLogin = false;

    @Column(name = "hold_minutes", nullable = false)
    @Builder.Default
    private short holdMinutes = DEFAULT_HOLD_MINUTES;

    @Column(name = "min_duration_minutes")
    private Short minDurationMinutes;

    @Column(name = "max_duration_minutes")
    private Short maxDurationMinutes;

    @Column(name = "max_hours_per_week", precision = 5, scale = 1)
    private BigDecimal maxHoursPerWeek;

    @Column(name = "min_advance_minutes", nullable = false)
    @Builder.Default
    private int minAdvanceMinutes = DEFAULT_MIN_ADVANCE_MINUTES;

    @Column(name = "max_advance_days", nullable = false)
    @Builder.Default
    private int maxAdvanceDays = DEFAULT_MAX_ADVANCE_DAYS;

    @Column(name = "free_cancel_hours", nullable = false)
    @Builder.Default
    private int freeCancelHours = DEFAULT_FREE_CANCEL_HOURS;

    @Column(name = "deposit_percent", nullable = false)
    @Builder.Default
    private short depositPercent = DEFAULT_DEPOSIT_PERCENT;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    @Builder.Default
    private Map<String, Object> extra = new LinkedHashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
