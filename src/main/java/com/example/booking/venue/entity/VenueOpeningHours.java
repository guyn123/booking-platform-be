package com.example.booking.venue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.*;

import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "venue_opening_hours")
@IdClass(VenueOpeningHoursId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VenueOpeningHours {

    @Id
    @Column(name = "venue_id", nullable = false)
    private UUID venueId;

    @Id
    @Column(name = "day_of_week", nullable = false)
    private short dayOfWeek;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "open_time", nullable = false)
    private LocalTime openTime;

    @Column(name = "close_time", nullable = false)
    private LocalTime closeTime;
}
