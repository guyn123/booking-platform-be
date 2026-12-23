package com.example.booking.policy.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.dto.BookingPolicyResponse;
import com.example.booking.policy.dto.UpsertBookingPolicyRequest;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingPolicyServiceTest {

    @Mock
    private BookingPolicyRepository policyRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private ResourceTypeRepository resourceTypeRepository;

    private BookingPolicyService policyService;

    @BeforeEach
    void setUp() {
        policyService = new BookingPolicyService(policyRepository, venueRepository, resourceTypeRepository);
    }

    @Test
    void upsertPolicy_newPolicy_createsWithDefaultsAndValidatedFields() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        UUID policyId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone").build();
        ResourceType type = ResourceType.builder()
                .id(typeId)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));
        when(policyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.empty());
        when(policyRepository.save(any(BookingPolicy.class))).thenAnswer(inv -> {
            BookingPolicy saved = inv.getArgument(0);
            saved.setId(policyId);
            return saved;
        });

        UpsertBookingPolicyRequest req = new UpsertBookingPolicyRequest(
                true, (short) 15, (short) 60, (short) 180, new BigDecimal("10.5"),
                30, 14, 4, (short) 30, Map.of("allowReschedule", true)
        );

        BookingPolicyResponse res = policyService.upsertPolicy(tenantId, venueId, typeId, req);

        assertThat(res.id()).isEqualTo(policyId);
        assertThat(res.requireLogin()).isTrue();
        assertThat(res.holdMinutes()).isEqualTo((short) 15);
        assertThat(res.minDurationMinutes()).isEqualTo((short) 60);
        assertThat(res.maxDurationMinutes()).isEqualTo((short) 180);
        assertThat(res.depositPercent()).isEqualTo((short) 30);
        assertThat(res.resourceTypeCode()).isEqualTo("BADMINTON");
    }

    @Test
    void upsertPolicy_minDurationGreaterThanMaxDuration_throwsInvalidBookingPolicy() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).build();
        ResourceType type = ResourceType.builder().id(typeId).code("BADMINTON").name("Cầu lông").build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));

        UpsertBookingPolicyRequest req = new UpsertBookingPolicyRequest(
                false, (short) 10, (short) 180, (short) 60, null, 0, 30, 2, (short) 0, null
        );

        assertThatThrownBy(() -> policyService.upsertPolicy(tenantId, venueId, typeId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BOOKING_POLICY);
    }

    @Test
    void upsertPolicy_otherTenantVenue_throwsVenueNotFound() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.empty());

        UpsertBookingPolicyRequest req = new UpsertBookingPolicyRequest(
                false, (short) 10, null, null, null, 0, 30, 2, (short) 0, null
        );

        assertThatThrownBy(() -> policyService.upsertPolicy(tenantId, venueId, typeId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_NOT_FOUND);
    }
}
