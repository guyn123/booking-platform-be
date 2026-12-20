package com.example.booking.tenant.service;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Nghiệp vụ khởi tạo và quản lý thông tin Tenant (tổ chức/chủ cơ sở).
 */
@Service
@RequiredArgsConstructor
public class TenantService {

    private final TenantRepository tenantRepository;
    private final PlanRepository planRepository;
    private final AppUserRepository appUserRepository;

    @Transactional
    public TenantResponse createMyTenant(UUID userId, CreateTenantRequest request) {
        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        if (user.getRole() == UserRole.STAFF || user.getRole() == UserRole.SUPER_ADMIN) {
            throw new AppException(ErrorCode.FORBIDDEN, "Vai trò hiện tại không thể tự khởi tạo tổ chức");
        }
        if (user.getTenantId() != null) {
            throw new AppException(ErrorCode.TENANT_ALREADY_EXISTS);
        }

        Plan freePlan = planRepository.findById(Plan.FREE_CODE)
                .orElseGet(() -> planRepository.save(Plan.defaultFreePlan()));

        Tenant tenant = Tenant.builder()
                .name(request.name().trim())
                .status(TenantStatus.ACTIVE)
                .planCode(freePlan.getCode())
                .build();
        Tenant savedTenant = tenantRepository.save(tenant);

        user.setRole(UserRole.OWNER);
        user.setTenantId(savedTenant.getId());
        appUserRepository.save(user);

        return TenantResponse.from(savedTenant, freePlan);
    }

    @Transactional(readOnly = true)
    public TenantResponse getMyTenant(UUID tenantId) {
        Tenant tenant = requireTenant(tenantId);
        Plan plan = planRepository.findById(tenant.getPlanCode()).orElse(null);
        return TenantResponse.from(tenant, plan);
    }

    @Transactional
    public TenantResponse updateMyTenant(UUID tenantId, UpdateTenantRequest request) {
        Tenant tenant = requireTenant(tenantId);
        tenant.setName(request.name().trim());
        Tenant saved = tenantRepository.save(tenant);
        Plan plan = planRepository.findById(saved.getPlanCode()).orElse(null);
        return TenantResponse.from(saved, plan);
    }

    private Tenant requireTenant(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.TENANT_NOT_FOUND);
        }
        return tenantRepository.findById(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));
    }
}
