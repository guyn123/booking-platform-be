package com.example.booking.customerflag.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.customerflag.dto.*;
import com.example.booking.customerflag.entity.CustomerFlag;
import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import com.example.booking.customerflag.repository.CustomerFlagRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

/**
 * Nghiệp vụ quản lý danh sách cờ khách hàng ({@code customer_flag}) cô lập theo {@code tenant_id},
 * hỗ trợ đánh giá chặn ({@code BLOCK}) hoặc ép đặt cọc ({@code REQUIRE_DEPOSIT}) khi đặt chỗ mới.
 */
@Service
@RequiredArgsConstructor
public class CustomerFlagService {

    public static final short FORCED_DEPOSIT_PERCENT = 50;

    private final CustomerFlagRepository customerFlagRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public record CustomerFlagEvaluation(Optional<CustomerFlag> matchedFlag) {

        public static CustomerFlagEvaluation none() {
            return new CustomerFlagEvaluation(Optional.empty());
        }

        public boolean isBlocked() {
            return matchedFlag.isPresent() && matchedFlag.get().getAction() == CustomerFlagAction.BLOCK;
        }

        public boolean requiresDeposit() {
            return matchedFlag.isPresent() && matchedFlag.get().getAction() == CustomerFlagAction.REQUIRE_DEPOSIT;
        }

        /**
         * Nếu khách bị gắn cờ {@code REQUIRE_DEPOSIT} nhưng chính sách sân đang để cọc 0%,
         * tự động áp dụng mức cọc bắt buộc 50% tổng tiền đơn đặt.
         */
        public long resolveEffectiveDeposit(long priceTotal, long policyDepositRequired) {
            if (policyDepositRequired > 0 || priceTotal <= 0 || !requiresDeposit()) {
                return policyDepositRequired;
            }
            return Math.max(1L, Math.round(priceTotal * (FORCED_DEPOSIT_PERCENT / 100.0)));
        }

        public short resolveEffectiveDepositPercent(long priceTotal, short policyDepositPercent, long policyDepositRequired) {
            if (policyDepositRequired > 0 || priceTotal <= 0 || !requiresDeposit()) {
                return policyDepositPercent;
            }
            return FORCED_DEPOSIT_PERCENT;
        }
    }

    @Transactional(readOnly = true)
    public List<CustomerFlagResponse> listFlags(UUID tenantId, CustomerFlagAction actionFilter, String query) {
        UUID validTenantId = requireTenantId(tenantId);
        List<CustomerFlag> flags = actionFilter == null
                ? customerFlagRepository.findAllByTenantIdOrderByUpdatedAtDesc(validTenantId)
                : customerFlagRepository.findAllByTenantIdAndActionOrderByUpdatedAtDesc(validTenantId, actionFilter);

        String keyword = trimToNull(query);
        if (keyword == null) {
            return flags.stream().map(CustomerFlagResponse::from).toList();
        }
        String lowerKeyword = keyword.toLowerCase(Locale.ROOT);
        String compactPhoneKeyword = keyword.replaceAll("[\\s.\\-()]", "");

        return flags.stream()
                .filter(f -> matchesKeyword(f, lowerKeyword, compactPhoneKeyword))
                .map(CustomerFlagResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CustomerFlag> findAllForTenant(UUID tenantId) {
        if (tenantId == null) {
            return List.of();
        }
        return customerFlagRepository.findAllByTenantIdOrderByUpdatedAtDesc(tenantId);
    }

    @Transactional
    public CustomerFlagResponse createFlag(UUID tenantId, UUID actorUserId, CreateCustomerFlagRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        String normalizedEmail = normalizeEmail(request.email());
        String normalizedPhone = normalizePhone(request.phone());
        requireAtLeastOneContact(normalizedEmail, normalizedPhone);

        if (normalizedEmail != null
                && customerFlagRepository.findByTenantIdAndEmailIgnoreCase(validTenantId, normalizedEmail).isPresent()) {
            throw new AppException(ErrorCode.CUSTOMER_FLAG_ALREADY_EXISTS);
        }
        if (normalizedPhone != null
                && customerFlagRepository.findByTenantIdAndPhone(validTenantId, normalizedPhone).isPresent()) {
            throw new AppException(ErrorCode.CUSTOMER_FLAG_ALREADY_EXISTS);
        }

        Instant now = Instant.now(clock);
        short noShowCount = request.noShowCount() == null ? (short) 0 : request.noShowCount();
        CustomerFlag saved = customerFlagRepository.save(CustomerFlag.builder()
                .tenantId(validTenantId)
                .email(normalizedEmail)
                .phone(normalizedPhone)
                .action(request.action())
                .noShowCount(noShowCount)
                .reason(trimToNull(request.reason()))
                .createdBy(actorUserId)
                .createdAt(now)
                .updatedAt(now)
                .build());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("action", saved.getAction().name());
        detail.put("email", saved.getEmail());
        detail.put("phone", saved.getPhone());
        detail.put("reason", saved.getReason());
        auditLogService.record(validTenantId, "CUSTOMER_FLAG_CREATED", "CUSTOMER_FLAG", saved.getId().toString(), detail);

        return CustomerFlagResponse.from(saved);
    }

    @Transactional
    public CustomerFlagResponse updateFlag(UUID tenantId, UUID flagId, UpdateCustomerFlagRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        CustomerFlag existing = customerFlagRepository.findByIdAndTenantId(flagId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.CUSTOMER_FLAG_NOT_FOUND));

        String normalizedEmail = normalizeEmail(request.email());
        String normalizedPhone = normalizePhone(request.phone());
        requireAtLeastOneContact(normalizedEmail, normalizedPhone);

        if (normalizedEmail != null) {
            customerFlagRepository.findByTenantIdAndEmailIgnoreCase(validTenantId, normalizedEmail)
                    .filter(other -> !other.getId().equals(existing.getId()))
                    .ifPresent(other -> {
                        throw new AppException(ErrorCode.CUSTOMER_FLAG_ALREADY_EXISTS);
                    });
        }
        if (normalizedPhone != null) {
            customerFlagRepository.findByTenantIdAndPhone(validTenantId, normalizedPhone)
                    .filter(other -> !other.getId().equals(existing.getId()))
                    .ifPresent(other -> {
                        throw new AppException(ErrorCode.CUSTOMER_FLAG_ALREADY_EXISTS);
                    });
        }

        existing.setEmail(normalizedEmail);
        existing.setPhone(normalizedPhone);
        existing.setAction(request.action());
        if (request.noShowCount() != null) {
            existing.setNoShowCount(request.noShowCount());
        }
        existing.setReason(trimToNull(request.reason()));
        existing.setUpdatedAt(Instant.now(clock));

        CustomerFlag saved = customerFlagRepository.save(existing);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("action", saved.getAction().name());
        detail.put("email", saved.getEmail());
        detail.put("phone", saved.getPhone());
        detail.put("reason", saved.getReason());
        auditLogService.record(validTenantId, "CUSTOMER_FLAG_UPDATED", "CUSTOMER_FLAG", saved.getId().toString(), detail);
        return CustomerFlagResponse.from(saved);
    }

    @Transactional
    public void deleteFlag(UUID tenantId, UUID flagId) {
        UUID validTenantId = requireTenantId(tenantId);
        CustomerFlag existing = customerFlagRepository.findByIdAndTenantId(flagId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.CUSTOMER_FLAG_NOT_FOUND));
        customerFlagRepository.delete(existing);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("action", existing.getAction().name());
        detail.put("email", existing.getEmail());
        detail.put("phone", existing.getPhone());
        auditLogService.record(validTenantId, "CUSTOMER_FLAG_DELETED", "CUSTOMER_FLAG", existing.getId().toString(), detail);
    }

    /**
     * Đánh giá cờ khách hàng theo email và/hoặc SĐT trong phạm vi một tenant.
     * Nếu cả email và SĐT cùng khớp 2 bản ghi khác nhau, {@code BLOCK} luôn được ưu tiên cao hơn {@code REQUIRE_DEPOSIT}.
     */
    @Transactional(readOnly = true)
    public CustomerFlagEvaluation evaluateForTenant(UUID tenantId, String rawEmail, String rawPhone) {
        if (tenantId == null) {
            return CustomerFlagEvaluation.none();
        }
        String normalizedEmail = normalizeEmail(rawEmail);
        String normalizedPhone = normalizePhone(rawPhone);
        if (normalizedEmail == null && normalizedPhone == null) {
            return CustomerFlagEvaluation.none();
        }

        Optional<CustomerFlag> byEmail = normalizedEmail == null
                ? Optional.empty()
                : customerFlagRepository.findByTenantIdAndEmailIgnoreCase(tenantId, normalizedEmail);
        Optional<CustomerFlag> byPhone = normalizedPhone == null
                ? Optional.empty()
                : customerFlagRepository.findByTenantIdAndPhone(tenantId, normalizedPhone);

        return pickHigherSeverity(byEmail, byPhone);
    }

    /**
     * Ghi nhận 1 lần vắng mặt ({@code NO_SHOW}) cho khách hàng trong phạm vi tenant:
     * tăng {@code no_show_count} nếu đã có cờ, hoặc tạo mới cờ mặc định {@code REQUIRE_DEPOSIT}.
     */
    @Transactional
    public CustomerFlag recordNoShow(
            UUID tenantId,
            UUID actorUserId,
            String rawEmail,
            String rawPhone,
            CustomerFlagAction requestedAction,
            String reason
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        String normalizedEmail = normalizeEmail(rawEmail);
        String normalizedPhone = normalizePhone(rawPhone);
        if (normalizedEmail == null && normalizedPhone == null) {
            return null;
        }

        Optional<CustomerFlag> byPhone = normalizedPhone == null
                ? Optional.empty()
                : customerFlagRepository.findByTenantIdAndPhone(validTenantId, normalizedPhone);
        Optional<CustomerFlag> byEmail = normalizedEmail == null
                ? Optional.empty()
                : customerFlagRepository.findByTenantIdAndEmailIgnoreCase(validTenantId, normalizedEmail);

        Optional<CustomerFlag> existingOpt = pickHigherSeverity(byEmail, byPhone).matchedFlag();
        Instant now = Instant.now(clock);
        String trimmedReason = trimToNull(reason);

        if (existingOpt.isPresent()) {
            CustomerFlag existing = existingOpt.get();
            short nextCount = (short) Math.min(Short.MAX_VALUE, existing.getNoShowCount() + 1);
            existing.setNoShowCount(nextCount);
            if (requestedAction != null) {
                existing.setAction(requestedAction);
            }
            if (trimmedReason != null) {
                existing.setReason(trimmedReason);
            }
            // Safely backfill missing email/phone only if not owned by a different flag in this tenant
            if (existing.getEmail() == null && normalizedEmail != null && byEmail.isEmpty()) {
                existing.setEmail(normalizedEmail);
            }
            if (existing.getPhone() == null && normalizedPhone != null && byPhone.isEmpty()) {
                existing.setPhone(normalizedPhone);
            }
            existing.setUpdatedAt(now);
            return customerFlagRepository.save(existing);
        }

        CustomerFlagAction action = requestedAction != null ? requestedAction : CustomerFlagAction.REQUIRE_DEPOSIT;
        return customerFlagRepository.save(CustomerFlag.builder()
                .tenantId(validTenantId)
                .email(normalizedEmail)
                .phone(normalizedPhone)
                .action(action)
                .noShowCount((short) 1)
                .reason(trimmedReason != null ? trimmedReason : "Không đến sân theo lịch đã đặt (No-show)")
                .createdBy(actorUserId)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    /**
     * Khớp cờ khách hàng từ danh sách đã tải sẵn theo lô (tránh N+1 query trên Lịch tổng).
     */
    public static CustomerFlagSummary matchSummaryFromList(
            List<CustomerFlag> tenantFlags,
            String rawEmail,
            String rawPhone
    ) {
        if (tenantFlags == null || tenantFlags.isEmpty()) {
            return null;
        }
        String email = normalizeEmail(rawEmail);
        String phone = normalizePhone(rawPhone);
        if (email == null && phone == null) {
            return null;
        }

        CustomerFlag best = null;
        for (CustomerFlag flag : tenantFlags) {
            boolean emailMatch = email != null && flag.getEmail() != null
                    && email.equalsIgnoreCase(flag.getEmail());
            boolean phoneMatch = phone != null && flag.getPhone() != null
                    && phone.equals(normalizePhone(flag.getPhone()));
            if (!emailMatch && !phoneMatch) {
                continue;
            }
            if (best == null || (flag.getAction() == CustomerFlagAction.BLOCK && best.getAction() != CustomerFlagAction.BLOCK)) {
                best = flag;
            }
        }
        return best == null ? null : CustomerFlagSummary.from(best);
    }

    public static String normalizeEmail(String rawEmail) {
        String trimmed = trimToNull(rawEmail);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    public static String normalizePhone(String rawPhone) {
        String trimmed = trimToNull(rawPhone);
        if (trimmed == null) {
            return null;
        }
        String compact = trimmed.replaceAll("[\\s.\\-()]", "");
        return compact.isEmpty() ? null : compact;
    }

    private static CustomerFlagEvaluation pickHigherSeverity(
            Optional<CustomerFlag> first,
            Optional<CustomerFlag> second
    ) {
        if (first.isPresent() && first.get().getAction() == CustomerFlagAction.BLOCK) {
            return new CustomerFlagEvaluation(first);
        }
        if (second.isPresent() && second.get().getAction() == CustomerFlagAction.BLOCK) {
            return new CustomerFlagEvaluation(second);
        }
        return new CustomerFlagEvaluation(first.isPresent() ? first : second);
    }

    private static boolean matchesKeyword(CustomerFlag flag, String lowerKeyword, String compactPhoneKeyword) {
        if (flag.getEmail() != null && flag.getEmail().toLowerCase(Locale.ROOT).contains(lowerKeyword)) {
            return true;
        }
        if (flag.getPhone() != null && !compactPhoneKeyword.isEmpty()
                && flag.getPhone().contains(compactPhoneKeyword)) {
            return true;
        }
        return flag.getReason() != null && flag.getReason().toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private static void requireAtLeastOneContact(String email, String phone) {
        if (email == null && phone == null) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Vui lòng nhập ít nhất email hoặc số điện thoại khách hàng"
            );
        }
    }

    private static UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
