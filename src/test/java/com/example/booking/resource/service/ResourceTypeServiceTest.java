package com.example.booking.resource.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.resource.dto.CreateResourceTypeRequest;
import com.example.booking.resource.dto.ResourceTypeResponse;
import com.example.booking.resource.dto.UpdateResourceTypeRequest;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResourceTypeServiceTest {

    @Mock
    private ResourceTypeRepository resourceTypeRepository;

    @Mock
    private ResourceRepository resourceRepository;

    private ResourceTypeService resourceTypeService;

    @BeforeEach
    void setUp() {
        resourceTypeService = new ResourceTypeService(resourceTypeRepository, resourceRepository);
    }

    @Test
    void listAvailableForTenant_returnsSystemAndTenantTypes() {
        UUID tenantId = UUID.randomUUID();
        ResourceType systemType = ResourceType.builder()
                .id(UUID.randomUUID())
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .build();
        ResourceType customType = ResourceType.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .code("VIP_ROOM")
                .name("Phòng VIP")
                .category(ResourceCategory.HOC_TAP)
                .slotMinutes((short) 30)
                .build();

        when(resourceTypeRepository.findAllAvailableForTenant(tenantId, null, false))
                .thenReturn(List.of(systemType, customType));

        List<ResourceTypeResponse> result = resourceTypeService.listAvailableForTenant(tenantId, null, false);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).system()).isTrue();
        assertThat(result.get(1).system()).isFalse();
        assertThat(result.get(1).tenantId()).isEqualTo(tenantId);
    }

    @Test
    void createCustomType_validRequest_normalizesCodeAndSaves() {
        UUID tenantId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        CreateResourceTypeRequest request = new CreateResourceTypeRequest(
                "pickleball_indoor",
                "Pickleball trong nhà",
                ResourceCategory.THE_THAO,
                "pickleball",
                (short) 90,
                List.of(Map.of("key", "indoor", "type", "boolean", "label", "Trong nhà")),
                List.of(),
                "DEFAULT",
                10
        );

        when(resourceTypeRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, "PICKLEBALL_INDOOR"))
                .thenReturn(false);
        when(resourceTypeRepository.save(any(ResourceType.class))).thenAnswer(inv -> {
            ResourceType entity = inv.getArgument(0);
            entity.setId(typeId);
            return entity;
        });

        ResourceTypeResponse response = resourceTypeService.createCustomType(tenantId, request);

        assertThat(response.id()).isEqualTo(typeId);
        assertThat(response.tenantId()).isEqualTo(tenantId);
        assertThat(response.system()).isFalse();
        assertThat(response.code()).isEqualTo("PICKLEBALL_INDOOR");
        assertThat(response.slotMinutes()).isEqualTo((short) 90);
        assertThat(response.attributeSchema()).hasSize(1);
    }

    @Test
    void createCustomType_invalidSlotMinutes_throwsInvalidSlotMinutes() {
        UUID tenantId = UUID.randomUUID();
        CreateResourceTypeRequest request = new CreateResourceTypeRequest(
                "CUSTOM_25",
                "Loại 25 phút",
                ResourceCategory.THE_THAO,
                null,
                (short) 25,
                null,
                null,
                null,
                null
        );

        assertThatThrownBy(() -> resourceTypeService.createCustomType(tenantId, request))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_SLOT_MINUTES);
    }

    @Test
    void createCustomType_duplicateCodeInTenant_throwsConflict() {
        UUID tenantId = UUID.randomUUID();
        CreateResourceTypeRequest request = new CreateResourceTypeRequest(
                "STUDIO",
                "Studio",
                ResourceCategory.HOC_TAP,
                null,
                (short) 60,
                null,
                null,
                null,
                null
        );
        when(resourceTypeRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, "STUDIO"))
                .thenReturn(true);

        assertThatThrownBy(() -> resourceTypeService.createCustomType(tenantId, request))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_TYPE_CODE_ALREADY_EXISTS);
    }

    @Test
    void updateCustomType_systemResourceType_throwsForbidden() {
        UUID tenantId = UUID.randomUUID();
        UUID systemTypeId = UUID.randomUUID();
        ResourceType systemType = ResourceType.builder()
                .id(systemTypeId)
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .build();

        when(resourceTypeRepository.findAccessibleById(systemTypeId, tenantId))
                .thenReturn(Optional.of(systemType));

        UpdateResourceTypeRequest req = new UpdateResourceTypeRequest(
                "BADMINTON", "Hacked", ResourceCategory.THE_THAO, null, (short) 60, null, null, null, 0, true
        );

        assertThatThrownBy(() -> resourceTypeService.updateCustomType(tenantId, systemTypeId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void deleteCustomType_referencedByResource_throwsResourceTypeInUse() {
        UUID tenantId = UUID.randomUUID();
        UUID customTypeId = UUID.randomUUID();
        ResourceType customType = ResourceType.builder()
                .id(customTypeId)
                .tenantId(tenantId)
                .code("CUSTOM_A")
                .name("Custom A")
                .category(ResourceCategory.HOC_TAP)
                .build();

        when(resourceTypeRepository.findAccessibleById(customTypeId, tenantId))
                .thenReturn(Optional.of(customType));
        when(resourceRepository.existsByResourceTypeId(customTypeId)).thenReturn(true);

        assertThatThrownBy(() -> resourceTypeService.deleteCustomType(tenantId, customTypeId))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_TYPE_IN_USE);
    }

    @Test
    void deleteCustomType_unusedTenantType_deletesSuccessfully() {
        UUID tenantId = UUID.randomUUID();
        UUID customTypeId = UUID.randomUUID();
        ResourceType customType = ResourceType.builder()
                .id(customTypeId)
                .tenantId(tenantId)
                .code("CUSTOM_UNUSED")
                .name("Unused")
                .category(ResourceCategory.HOC_TAP)
                .build();

        when(resourceTypeRepository.findAccessibleById(customTypeId, tenantId))
                .thenReturn(Optional.of(customType));
        when(resourceRepository.existsByResourceTypeId(customTypeId)).thenReturn(false);

        resourceTypeService.deleteCustomType(tenantId, customTypeId);

        verify(resourceTypeRepository).delete(customType);
    }
}
