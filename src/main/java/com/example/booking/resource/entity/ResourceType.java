package com.example.booking.resource.entity;

import com.example.booking.resource.entity.enums.ResourceCategory;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "resource_type")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ResourceType {

    public static final short DEFAULT_SLOT_MINUTES = 60;
    public static final String DEFAULT_POLICY_KEY = "DEFAULT";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ResourceCategory category;

    private String icon;

    @Column(name = "slot_minutes", nullable = false)
    @Builder.Default
    private short slotMinutes = DEFAULT_SLOT_MINUTES;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attribute_schema", nullable = false)
    @Builder.Default
    private List<Map<String, Object>> attributeSchema = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filter_schema", nullable = false)
    @Builder.Default
    private List<Map<String, Object>> filterSchema = new ArrayList<>();

    @Column(name = "policy_key", nullable = false)
    @Builder.Default
    private String policyKey = DEFAULT_POLICY_KEY;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private int sortOrder = 0;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;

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
