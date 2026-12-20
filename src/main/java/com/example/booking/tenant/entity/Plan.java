package com.example.booking.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "plan")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Plan {

    public static final String FREE_CODE = "FREE";

    @Id
    @Column(name = "code", nullable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "max_resources")
    private Integer maxResources;

    @Column(name = "has_reports", nullable = false)
    @Builder.Default
    private boolean hasReports = false;

    @Column(name = "price_vnd_per_month", nullable = false)
    @Builder.Default
    private long priceVndPerMonth = 0L;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    public static Plan defaultFreePlan() {
        return Plan.builder()
                .code(FREE_CODE)
                .name("Miễn phí")
                .maxResources(5)
                .hasReports(false)
                .priceVndPerMonth(0L)
                .active(true)
                .build();
    }
}
