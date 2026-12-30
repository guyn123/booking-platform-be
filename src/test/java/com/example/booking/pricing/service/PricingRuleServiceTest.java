package com.example.booking.pricing.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.dto.CreatePricingRuleRequest;
import com.example.booking.pricing.dto.PricingRuleResponse;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingRuleServiceTest {

    @Mock
    private PricingRuleRepository pricingRuleRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private ResourceTypeRepository resourceTypeRepository;

    @Mock
    private ResourceRepository resourceRepository;

    @Mock
    private BookingPolicyRepository bookingPolicyRepository;

    private PricingRuleService pricingRuleService;

    @BeforeEach
    void setUp() {
        pricingRuleService = new PricingRuleService(
                pricingRuleRepository,
                venueRepository,
                resourceTypeRepository,
                resourceRepository,
                bookingPolicyRepository,
                new PricingCalculatorService()
        );
    }

    @Test
    void createRule_bothResourceTypeAndResourceProvided_throwsInvalidPricingRule() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId))
                .thenReturn(Optional.of(Venue.builder().id(venueId).tenantId(tenantId).build()));

        CreatePricingRuleRequest req = new CreatePricingRuleRequest(
                UUID.randomUUID(), UUID.randomUUID(), "Invalid Scope",
                List.of((short) 1), LocalTime.of(8, 0), LocalTime.of(12, 0),
                100_000L, 0, null, null, true
        );

        assertThatThrownBy(() -> pricingRuleService.createRule(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PRICING_RULE);
    }

    @Test
    void createRule_startTimeAfterOrEqualEndTime_throwsInvalidPricingRule() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId))
                .thenReturn(Optional.of(Venue.builder().id(venueId).tenantId(tenantId).build()));

        CreatePricingRuleRequest req = new CreatePricingRuleRequest(
                null, null, "Bad Hours",
                List.of((short) 1, (short) 2), LocalTime.of(22, 0), LocalTime.of(18, 0),
                100_000L, 0, null, null, true
        );

        assertThatThrownBy(() -> pricingRuleService.createRule(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PRICING_RULE);
    }

    @Test
    void createRule_validFromAfterValidTo_throwsInvalidPricingRule() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId))
                .thenReturn(Optional.of(Venue.builder().id(venueId).tenantId(tenantId).build()));

        CreatePricingRuleRequest req = new CreatePricingRuleRequest(
                null, null, "Bad Dates",
                List.of((short) 1), LocalTime.of(8, 0), LocalTime.of(12, 0),
                100_000L, 0, LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 1), true
        );

        assertThatThrownBy(() -> pricingRuleService.createRule(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PRICING_RULE);
    }

    @Test
    void createRule_validRequest_normalizesDaysOfWeekAndSaves() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId))
                .thenReturn(Optional.of(Venue.builder().id(venueId).tenantId(tenantId).build()));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId))
                .thenReturn(Optional.of(ResourceType.builder().id(typeId).name("Cầu lông").build()));
        when(pricingRuleRepository.save(any(PricingRule.class))).thenAnswer(inv -> {
            PricingRule saved = inv.getArgument(0);
            saved.setId(ruleId);
            return saved;
        });

        CreatePricingRuleRequest req = new CreatePricingRuleRequest(
                typeId, null, "Giờ vàng cuối tuần",
                List.of((short) 7, (short) 6, (short) 6),
                LocalTime.of(17, 0), LocalTime.of(22, 0),
                150_000L, 10, null, null, true
        );

        PricingRuleResponse res = pricingRuleService.createRule(tenantId, venueId, req);

        assertThat(res.id()).isEqualTo(ruleId);
        assertThat(res.daysOfWeek()).containsExactly((short) 6, (short) 7);
        assertThat(res.resourceTypeName()).isEqualTo("Cầu lông");
        assertThat(res.pricePerHour()).isEqualTo(150_000L);
    }

    @Test
    void listRules_typeScopedAndVenueWideRulesWithNullIds_doesNotThrowNpe() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        PricingRule typeScoped = PricingRule.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .resourceId(null)
                .name("Giá theo loại sân")
                .daysOfWeek(List.of((short) 1, (short) 2))
                .startTime(LocalTime.of(6, 0))
                .endTime(LocalTime.of(22, 0))
                .pricePerHour(120_000L)
                .active(true)
                .build();

        PricingRule venueWide = PricingRule.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(null)
                .resourceId(null)
                .name("Giá toàn cơ sở")
                .daysOfWeek(List.of((short) 1))
                .startTime(LocalTime.of(6, 0))
                .endTime(LocalTime.of(12, 0))
                .pricePerHour(90_000L)
                .active(true)
                .build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId))
                .thenReturn(Optional.of(Venue.builder().id(venueId).tenantId(tenantId).build()));
        when(pricingRuleRepository.findAllInVenue(venueId, tenantId, null, null, false))
                .thenReturn(List.of(typeScoped, venueWide));
        when(resourceTypeRepository.findAllByIdIn(java.util.Set.of(typeId)))
                .thenReturn(List.of(ResourceType.builder().id(typeId).name("Cầu lông").build()));

        List<PricingRuleResponse> results = pricingRuleService.listRules(tenantId, venueId, null, null, false);

        assertThat(results).hasSize(2);
        assertThat(results.get(0).resourceTypeName()).isEqualTo("Cầu lông");
        assertThat(results.get(0).resourceName()).isNull();
        assertThat(results.get(1).resourceTypeName()).isNull();
        assertThat(results.get(1).resourceName()).isNull();
    }
}
