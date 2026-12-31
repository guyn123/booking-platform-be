package com.example.booking.customerflag.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.customerflag.dto.CreateCustomerFlagRequest;
import com.example.booking.customerflag.dto.CustomerFlagResponse;
import com.example.booking.customerflag.dto.UpdateCustomerFlagRequest;
import com.example.booking.customerflag.entity.CustomerFlag;
import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import com.example.booking.customerflag.repository.CustomerFlagRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerFlagServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T08:00:00Z");

    @Mock
    private CustomerFlagRepository customerFlagRepository;

    @Mock
    private AuditLogService auditLogService;

    private CustomerFlagService service;

    @BeforeEach
    void setUp() {
        service = new CustomerFlagService(customerFlagRepository, auditLogService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createFlag_normalizesEmailAndPhoneAndSavesInTenant() {
        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        when(customerFlagRepository.findByTenantIdAndEmailIgnoreCase(tenantId, "boom@example.com"))
                .thenReturn(Optional.empty());
        when(customerFlagRepository.findByTenantIdAndPhone(tenantId, "0912345678"))
                .thenReturn(Optional.empty());
        when(customerFlagRepository.save(any(CustomerFlag.class))).thenAnswer(inv -> {
            CustomerFlag f = inv.getArgument(0);
            f.setId(UUID.randomUUID());
            return f;
        });

        CustomerFlagResponse res = service.createFlag(
                tenantId,
                actorId,
                new CreateCustomerFlagRequest(
                        "  BOOM@Example.COM ",
                        "0912 345-678",
                        CustomerFlagAction.BLOCK,
                        (short) 2,
                        "Bùng sân 2 lần liên tiếp"
                )
        );

        assertThat(res.email()).isEqualTo("boom@example.com");
        assertThat(res.phone()).isEqualTo("0912345678");
        assertThat(res.action()).isEqualTo(CustomerFlagAction.BLOCK);
        assertThat(res.noShowCount()).isEqualTo((short) 2);
    }

    @Test
    void createFlag_missingBothEmailAndPhone_throwsValidationError() {
        UUID tenantId = UUID.randomUUID();

        assertThatThrownBy(() -> service.createFlag(
                tenantId,
                UUID.randomUUID(),
                new CreateCustomerFlagRequest("  ", null, CustomerFlagAction.REQUIRE_DEPOSIT, null, "No contact")
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void evaluateForTenant_blockTakesPrecedenceOverRequireDeposit() {
        UUID tenantId = UUID.randomUUID();
        CustomerFlag emailFlag = CustomerFlag.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .email("risk@example.com")
                .action(CustomerFlagAction.REQUIRE_DEPOSIT)
                .noShowCount((short) 1)
                .build();
        CustomerFlag phoneFlag = CustomerFlag.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .phone("0909888777")
                .action(CustomerFlagAction.BLOCK)
                .noShowCount((short) 3)
                .build();

        when(customerFlagRepository.findByTenantIdAndEmailIgnoreCase(tenantId, "risk@example.com"))
                .thenReturn(Optional.of(emailFlag));
        when(customerFlagRepository.findByTenantIdAndPhone(tenantId, "0909888777"))
                .thenReturn(Optional.of(phoneFlag));

        CustomerFlagService.CustomerFlagEvaluation eval =
                service.evaluateForTenant(tenantId, "RISK@EXAMPLE.COM", "0909 888 777");

        assertThat(eval.isBlocked()).isTrue();
        assertThat(eval.matchedFlag()).contains(phoneFlag);
    }

    @Test
    void evaluateForTenant_requireDepositForces50PercentWhenPolicyIsZero() {
        UUID tenantId = UUID.randomUUID();
        CustomerFlag phoneFlag = CustomerFlag.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .phone("0988111222")
                .action(CustomerFlagAction.REQUIRE_DEPOSIT)
                .noShowCount((short) 1)
                .build();

        when(customerFlagRepository.findByTenantIdAndPhone(tenantId, "0988111222"))
                .thenReturn(Optional.of(phoneFlag));

        CustomerFlagService.CustomerFlagEvaluation eval =
                service.evaluateForTenant(tenantId, null, "0988 111 222");

        assertThat(eval.isBlocked()).isFalse();
        assertThat(eval.requiresDeposit()).isTrue();
        assertThat(eval.resolveEffectiveDeposit(200_000L, 0L)).isEqualTo(100_000L);
        assertThat(eval.resolveEffectiveDeposit(200_000L, 60_000L)).isEqualTo(60_000L);
    }

    @Test
    void recordNoShow_incrementsExistingFlagOrCreatesRequireDepositFlag() {
        UUID tenantId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        CustomerFlag existing = CustomerFlag.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .phone("0911222333")
                .action(CustomerFlagAction.REQUIRE_DEPOSIT)
                .noShowCount((short) 1)
                .build();

        when(customerFlagRepository.findByTenantIdAndPhone(tenantId, "0911222333"))
                .thenReturn(Optional.of(existing));
        when(customerFlagRepository.save(any(CustomerFlag.class))).thenAnswer(inv -> inv.getArgument(0));

        CustomerFlag updated = service.recordNoShow(
                tenantId, staffId, null, "0911 222 333", CustomerFlagAction.BLOCK, "Vắng lần 2"
        );

        assertThat(updated.getNoShowCount()).isEqualTo((short) 2);
        assertThat(updated.getAction()).isEqualTo(CustomerFlagAction.BLOCK);
        assertThat(updated.getReason()).isEqualTo("Vắng lần 2");
    }

    @Test
    void updateFlag_otherTenant_throwsCustomerFlagNotFound() {
        UUID tenantId = UUID.randomUUID();
        UUID flagId = UUID.randomUUID();
        when(customerFlagRepository.findByIdAndTenantId(flagId, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateFlag(
                tenantId, flagId,
                new UpdateCustomerFlagRequest("a@b.com", null, CustomerFlagAction.BLOCK, (short) 1, "x")
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.CUSTOMER_FLAG_NOT_FOUND);
    }
}
