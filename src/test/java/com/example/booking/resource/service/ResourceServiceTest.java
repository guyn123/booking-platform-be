package com.example.booking.resource.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.resource.dto.CreateResourceRequest;
import com.example.booking.resource.dto.ResourceResponse;
import com.example.booking.resource.dto.TenantResourceUsageResponse;
import com.example.booking.resource.dto.UpdateResourceRequest;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.resource.repository.TenantResourceUsageRepository;
import com.example.booking.resource.repository.TenantResourceUsageRepository.TenantResourceUsage;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResourceServiceTest {

    @Mock
    private ResourceRepository resourceRepository;

    @Mock
    private ResourceTypeRepository resourceTypeRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private TenantResourceUsageRepository usageRepository;

    private ResourceService resourceService;

    @BeforeEach
    void setUp() {
        resourceService = new ResourceService(
                resourceRepository,
                resourceTypeRepository,
                venueRepository,
                tenantRepository,
                usageRepository
        );
    }

    @Test
    void createResource_withinPlanLimit_locksTenantAndSavesResource() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        UUID resourceId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone").build();
        ResourceType type = ResourceType.builder()
                .id(typeId)
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .active(true)
                .build();
        Tenant tenant = Tenant.builder().id(tenantId).name("FitZone").planCode("FREE").build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));
        when(resourceRepository.existsByVenueIdAndNameIgnoreCase(venueId, "Sân 01")).thenReturn(false);
        when(tenantRepository.findByIdForUpdate(tenantId)).thenReturn(Optional.of(tenant));
        when(usageRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(new TenantResourceUsage(tenantId, "FREE", 5, false, 2L)));
        when(resourceRepository.save(any(Resource.class))).thenAnswer(inv -> {
            Resource r = inv.getArgument(0);
            r.setId(resourceId);
            return r;
        });

        CreateResourceRequest req = new CreateResourceRequest(
                typeId,
                " Sân 01 ",
                "Thảm tiêu chuẩn",
                4,
                Map.of("surface", "Thảm PVC", "indoor", true),
                true,
                1
        );

        ResourceResponse res = resourceService.createResource(tenantId, venueId, req);

        assertThat(res.id()).isEqualTo(resourceId);
        assertThat(res.name()).isEqualTo("Sân 01");
        assertThat(res.resourceTypeCode()).isEqualTo("BADMINTON");
        assertThat(res.attributes()).containsEntry("surface", "Thảm PVC");
        verify(tenantRepository).findByIdForUpdate(tenantId);
    }

    @Test
    void createResource_atPlanMaxResourcesLimit_throwsResourceLimitExceeded() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone").build();
        ResourceType type = ResourceType.builder()
                .id(typeId)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .active(true)
                .build();
        Tenant tenant = Tenant.builder().id(tenantId).name("FitZone").planCode("FREE").build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));
        when(resourceRepository.existsByVenueIdAndNameIgnoreCase(venueId, "Sân 06")).thenReturn(false);
        when(tenantRepository.findByIdForUpdate(tenantId)).thenReturn(Optional.of(tenant));
        when(usageRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(new TenantResourceUsage(tenantId, "FREE", 5, false, 5L)));

        CreateResourceRequest req = new CreateResourceRequest(typeId, "Sân 06", null, 4, null, true, 6);

        assertThatThrownBy(() -> resourceService.createResource(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_LIMIT_EXCEEDED);

        verify(resourceRepository, never()).save(any());
    }

    @Test
    void createResource_inactiveWhenAtLimit_allowsCreationWithoutConsumingQuota() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone").build();
        ResourceType type = ResourceType.builder()
                .id(typeId)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .active(true)
                .build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));
        when(resourceRepository.existsByVenueIdAndNameIgnoreCase(venueId, "Sân dự phòng")).thenReturn(false);
        when(resourceRepository.save(any(Resource.class))).thenAnswer(inv -> {
            Resource r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        CreateResourceRequest req = new CreateResourceRequest(typeId, "Sân dự phòng", null, 4, null, false, 6);

        ResourceResponse res = resourceService.createResource(tenantId, venueId, req);

        assertThat(res.active()).isFalse();
        verify(usageRepository, never()).findByTenantId(any());
    }

    @Test
    void createResource_unlimitedPlan_allowsCreationWhenMaxResourcesIsNull() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).slug("pro-club").build();
        ResourceType type = ResourceType.builder()
                .id(typeId)
                .code("TENNIS")
                .name("Tennis")
                .category(ResourceCategory.THE_THAO)
                .active(true)
                .build();
        Tenant tenant = Tenant.builder().id(tenantId).name("Pro Club").planCode("PRO").build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));
        when(resourceRepository.existsByVenueIdAndNameIgnoreCase(venueId, "Sân 99")).thenReturn(false);
        when(tenantRepository.findByIdForUpdate(tenantId)).thenReturn(Optional.of(tenant));
        when(usageRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(new TenantResourceUsage(tenantId, "PRO", null, true, 50L)));
        when(resourceRepository.save(any(Resource.class))).thenAnswer(inv -> {
            Resource r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        CreateResourceRequest req = new CreateResourceRequest(typeId, "Sân 99", null, 4, null, true, 99);

        ResourceResponse res = resourceService.createResource(tenantId, venueId, req);

        assertThat(res.name()).isEqualTo("Sân 99");
        assertThat(res.active()).isTrue();
    }

    @Test
    void updateResource_reactivatingWhenAtLimit_throwsResourceLimitExceeded() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID resourceId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).build();
        Resource existing = Resource.builder()
                .id(resourceId)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .name("Sân 06")
                .active(false)
                .version(0L)
                .build();
        ResourceType type = ResourceType.builder()
                .id(typeId)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .active(true)
                .build();
        Tenant tenant = Tenant.builder().id(tenantId).planCode("FREE").build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceRepository.findByIdAndVenueIdAndTenantId(resourceId, venueId, tenantId))
                .thenReturn(Optional.of(existing));
        when(resourceTypeRepository.findAccessibleById(typeId, tenantId)).thenReturn(Optional.of(type));
        when(resourceRepository.existsByVenueIdAndNameIgnoreCaseAndIdNot(venueId, "Sân 06", resourceId))
                .thenReturn(false);
        when(tenantRepository.findByIdForUpdate(tenantId)).thenReturn(Optional.of(tenant));
        when(usageRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(new TenantResourceUsage(tenantId, "FREE", 5, false, 5L)));

        UpdateResourceRequest req = new UpdateResourceRequest(
                typeId, "Sân 06", null, 4, Map.of(), true, 6, 0L
        );

        assertThatThrownBy(() -> resourceService.updateResource(tenantId, venueId, resourceId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_LIMIT_EXCEEDED);
    }

    @Test
    void updateResource_staleVersion_throwsConcurrentModification() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID resourceId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).build();
        Resource existing = Resource.builder()
                .id(resourceId)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .name("Sân 01")
                .version(2L)
                .build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceRepository.findByIdAndVenueIdAndTenantId(resourceId, venueId, tenantId))
                .thenReturn(Optional.of(existing));

        UpdateResourceRequest req = new UpdateResourceRequest(
                typeId, "Sân 01 mới", null, 4, Map.of(), true, 0, 1L
        );

        assertThatThrownBy(() -> resourceService.updateResource(tenantId, venueId, resourceId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONCURRENT_MODIFICATION);
    }

    @Test
    void listResources_loadsResourceTypesInSingleBatchQuery() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();

        Venue venue = Venue.builder().id(venueId).tenantId(tenantId).build();
        Resource r1 = Resource.builder().id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId).resourceTypeId(typeId).name("Sân 01").build();
        Resource r2 = Resource.builder().id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId).resourceTypeId(typeId).name("Sân 02").build();
        ResourceType type = ResourceType.builder().id(typeId).code("BADMINTON").name("Cầu lông").category(ResourceCategory.THE_THAO).slotMinutes((short) 60).build();

        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceRepository.findAllInVenue(venueId, tenantId, null, false)).thenReturn(List.of(r1, r2));
        when(resourceTypeRepository.findAllByIdIn(anyCollection())).thenReturn(List.of(type));

        List<ResourceResponse> list = resourceService.listResources(tenantId, venueId, null, false);

        assertThat(list).hasSize(2);
        assertThat(list).allSatisfy(item -> assertThat(item.resourceTypeCode()).isEqualTo("BADMINTON"));
        verify(resourceTypeRepository).findAllByIdIn(anyCollection());
    }

    @Test
    void getTenantResourceUsage_returnsQuotaSummaryFromView() {
        UUID tenantId = UUID.randomUUID();
        when(usageRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(new TenantResourceUsage(tenantId, "FREE", 5, false, 3L)));

        TenantResourceUsageResponse res = resourceService.getTenantResourceUsage(tenantId);

        assertThat(res.planCode()).isEqualTo("FREE");
        assertThat(res.activeResources()).isEqualTo(3L);
        assertThat(res.maxResources()).isEqualTo(5);
        assertThat(res.remainingResources()).isEqualTo(2L);
        assertThat(res.hasReports()).isFalse();
    }
}
