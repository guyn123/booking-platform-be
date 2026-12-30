package com.example.booking.customerflag.entity;

import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Đánh dấu khách hàng có lịch sử vi phạm / no-show trong phạm vi từng tenant ({@code customer_flag}).
 */
@Entity
@Table(name = "customer_flag")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerFlag {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    private String email;

    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private CustomerFlagAction action = CustomerFlagAction.REQUIRE_DEPOSIT;

    @Column(name = "no_show_count", nullable = false)
    @Builder.Default
    private short noShowCount = 0;

    private String reason;

    @Column(name = "created_by")
    private UUID createdBy;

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
