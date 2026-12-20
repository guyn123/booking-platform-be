package com.example.booking.tenant.service;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.tenant.dto.CreateTenantRequest;
import com.example.booking.tenant.dto.TenantResponse;
import com.example.booking.tenant.dto.UpdateTenantRequest;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.PlanRepository;
import com.example.booking.tenant.repository.TenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantServiceTest {

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private AppUserRepository appUserRepository;

    private TenantService tenantService;

    @BeforeEach
    void setUp() {
        tenantService = new TenantService(tenantRepository, planRepository, appUserRepository);
    }

    @Test
    void createMyTenant_newCustomer_createsFreeTenantAndPromotesToOwner() {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        AppUser customer = AppUser.builder()
                .id(userId)
                .email("owner@fitzone.vn")
                .passwordHash("hash")
                .fullName("Chu San")
                .role(UserRole.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .build();
        Plan freePlan = Plan.defaultFreePlan();

        when(appUserRepository.findById(userId)).thenReturn(Optional.of(customer));
        when(planRepository.findById(Plan.FREE_CODE)).thenReturn(Optional.of(freePlan));
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(inv -> {
            Tenant t = inv.getArgument(0);
            t.setId(tenantId);
            return t;
        });

        TenantResponse res = tenantService.createMyTenant(userId, new CreateTenantRequest("  FitZone Sports  "));

        assertThat(res.id()).isEqualTo(tenantId);
        assertThat(res.name()).isEqualTo("FitZone Sports");
        assertThat(res.status()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(res.planCode()).isEqualTo(Plan.FREE_CODE);
        assertThat(customer.getRole()).isEqualTo(UserRole.OWNER);
        assertThat(customer.getTenantId()).isEqualTo(tenantId);
        verify(appUserRepository).save(customer);
    }

    @Test
    void createMyTenant_userAlreadyHasTenant_throwsConflict() {
        UUID userId = UUID.randomUUID();
        AppUser owner = AppUser.builder()
                .id(userId)
                .tenantId(UUID.randomUUID())
                .email("owner@fitzone.vn")
                .passwordHash("hash")
                .fullName("Chu San")
                .role(UserRole.OWNER)
                .status(UserStatus.ACTIVE)
                .build();
        when(appUserRepository.findById(userId)).thenReturn(Optional.of(owner));

        assertThatThrownBy(() -> tenantService.createMyTenant(userId, new CreateTenantRequest("Another")))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.TENANT_ALREADY_EXISTS);
    }

    @Test
    void createMyTenant_staffOrSuperAdmin_throwsForbidden() {
        UUID userId = UUID.randomUUID();
        AppUser staff = AppUser.builder()
                .id(userId)
                .email("staff@fitzone.vn")
                .passwordHash("hash")
                .fullName("Nhan Vien")
                .role(UserRole.STAFF)
                .status(UserStatus.ACTIVE)
                .build();
        when(appUserRepository.findById(userId)).thenReturn(Optional.of(staff));

        assertThatThrownBy(() -> tenantService.createMyTenant(userId, new CreateTenantRequest("Staff Tenant")))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void getMyTenant_nullOrMissingTenant_throwsNotFound() {
        assertThatThrownBy(() -> tenantService.getMyTenant(null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.TENANT_NOT_FOUND);
    }

    @Test
    void updateMyTenant_validOwner_updatesTenantName() {
        UUID tenantId = UUID.randomUUID();
        Tenant tenant = Tenant.builder()
                .id(tenantId)
                .name("Old Name")
                .status(TenantStatus.ACTIVE)
                .planCode(Plan.FREE_CODE)
                .build();
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(planRepository.findById(Plan.FREE_CODE)).thenReturn(Optional.of(Plan.defaultFreePlan()));

        TenantResponse res = tenantService.updateMyTenant(tenantId, new UpdateTenantRequest("  New Name  "));

        assertThat(res.name()).isEqualTo("New Name");
    }
}
