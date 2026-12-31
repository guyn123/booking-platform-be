package com.example.booking.venue.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.venue.dto.*;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ CRUD cơ sở (Venue) và cấu hình giờ mở cửa 7 ngày cô lập theo tenant_id.
 */
@Service
@RequiredArgsConstructor
public class VenueService {

    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final Pattern BANK_BIN_PATTERN = Pattern.compile("^\\d{6}$");
    private static final Pattern BANK_ACCOUNT_NO_PATTERN = Pattern.compile("^[A-Za-z0-9]{4,32}$");
    private static final BigDecimal MIN_LAT = new BigDecimal("-90");
    private static final BigDecimal MAX_LAT = new BigDecimal("90");
    private static final BigDecimal MIN_LNG = new BigDecimal("-180");
    private static final BigDecimal MAX_LNG = new BigDecimal("180");

    private final VenueRepository venueRepository;
    private final VenueOpeningHoursRepository openingHoursRepository;
    private final AuditLogService auditLogService;

    @Transactional
    public VenueResponse createVenue(UUID tenantId, CreateVenueRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        String normalizedSlug = normalizeAndValidateSlug(request.slug());
        validateCoordinates(request.latitude(), request.longitude());

        if (venueRepository.existsBySlugIgnoreCase(normalizedSlug)) {
            throw new AppException(ErrorCode.VENUE_SLUG_ALREADY_EXISTS);
        }

        List<OpeningHoursItemRequest> requestedHours = request.openingHours();
        if (requestedHours != null) {
            validateOpeningHoursItems(requestedHours);
        }

        Venue venue = Venue.builder()
                .tenantId(validTenantId)
                .slug(normalizedSlug)
                .name(request.name().trim())
                .description(trimToNull(request.description()))
                .address(request.address().trim())
                .ward(trimToNull(request.ward()))
                .district(trimToNull(request.district()))
                .city(request.city().trim())
                .latitude(request.latitude())
                .longitude(request.longitude())
                .phone(trimToNull(request.phone()))
                .contactEmail(normalizeEmail(request.contactEmail()))
                .timezone(resolveTimezone(request.timezone()))
                .status(VenueStatus.ACTIVE)
                .build();
        Venue savedVenue = venueRepository.save(venue);

        List<VenueOpeningHours> savedHours = List.of();
        if (requestedHours != null && !requestedHours.isEmpty()) {
            List<VenueOpeningHours> entities = buildSortedOpeningHours(
                    validTenantId, savedVenue.getId(), requestedHours
            );
            savedHours = openingHoursRepository.saveAll(entities);
        }

        return VenueResponse.from(savedVenue, savedHours);
    }

    @Transactional(readOnly = true)
    public List<VenueResponse> listMyVenues(UUID tenantId) {
        UUID validTenantId = requireTenantId(tenantId);
        List<Venue> venues = venueRepository.findAllByTenantIdOrderByCreatedAtAsc(validTenantId);
        if (venues.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<VenueOpeningHours>> hoursByVenueId = openingHoursRepository
                .findAllByTenantIdOrderByVenueIdAscDayOfWeekAsc(validTenantId)
                .stream()
                .collect(Collectors.groupingBy(VenueOpeningHours::getVenueId));

        return venues.stream()
                .map(venue -> VenueResponse.from(
                        venue,
                        hoursByVenueId.getOrDefault(venue.getId(), List.of())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public VenueResponse getMyVenue(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        Venue venue = requireVenueInTenant(venueId, validTenantId);
        List<VenueOpeningHours> hours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venue.getId(), validTenantId);
        return VenueResponse.from(venue, hours);
    }

    @Transactional
    public VenueResponse updateVenue(UUID tenantId, UUID venueId, UpdateVenueRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        Venue venue = requireVenueInTenant(venueId, validTenantId);

        if (request.version() != null && !Objects.equals(request.version(), venue.getVersion())) {
            throw new AppException(ErrorCode.CONCURRENT_MODIFICATION);
        }

        String normalizedSlug = normalizeAndValidateSlug(request.slug());
        validateCoordinates(request.latitude(), request.longitude());

        if (venueRepository.existsBySlugIgnoreCaseAndIdNot(normalizedSlug, venue.getId())) {
            throw new AppException(ErrorCode.VENUE_SLUG_ALREADY_EXISTS);
        }

        venue.setSlug(normalizedSlug);
        venue.setName(request.name().trim());
        venue.setDescription(trimToNull(request.description()));
        venue.setAddress(request.address().trim());
        venue.setWard(trimToNull(request.ward()));
        venue.setDistrict(trimToNull(request.district()));
        venue.setCity(request.city().trim());
        venue.setLatitude(request.latitude());
        venue.setLongitude(request.longitude());
        venue.setPhone(trimToNull(request.phone()));
        venue.setContactEmail(normalizeEmail(request.contactEmail()));
        venue.setTimezone(resolveTimezone(request.timezone()));
        if (request.status() != null) {
            venue.setStatus(request.status());
        }

        Venue saved = venueRepository.saveAndFlush(venue);
        List<VenueOpeningHours> hours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(saved.getId(), validTenantId);
        return VenueResponse.from(saved, hours);
    }

    @Transactional
    public void deleteVenue(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        Venue venue = requireVenueInTenant(venueId, validTenantId);
        openingHoursRepository.deleteAllByVenueIdAndTenantId(venue.getId(), validTenantId);
        venueRepository.delete(venue);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("venueName", venue.getName());
        detail.put("slug", venue.getSlug());
        auditLogService.record(validTenantId, "VENUE_DELETED", "VENUE", venue.getId().toString(), detail);
    }

    @Transactional(readOnly = true)
    public List<OpeningHoursResponse> getOpeningHours(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);
        return openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, validTenantId)
                .stream()
                .map(OpeningHoursResponse::from)
                .toList();
    }

    @Transactional
    public List<OpeningHoursResponse> replaceOpeningHours(
            UUID tenantId,
            UUID venueId,
            UpdateOpeningHoursRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        List<OpeningHoursItemRequest> items = request.hours();
        validateOpeningHoursItems(items);

        openingHoursRepository.deleteAllByVenueIdAndTenantId(venueId, validTenantId);
        openingHoursRepository.flush();

        if (items.isEmpty()) {
            return List.of();
        }

        List<VenueOpeningHours> saved = openingHoursRepository.saveAll(
                buildSortedOpeningHours(validTenantId, venueId, items)
        );
        return saved.stream().map(OpeningHoursResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public SlugCheckResponse checkSlug(String rawSlug, UUID excludeVenueId) {
        String normalized = rawSlug == null ? "" : rawSlug.trim().toLowerCase();
        boolean valid = isValidSlugFormat(normalized);
        if (!valid) {
            return new SlugCheckResponse(normalized, false, false);
        }
        boolean taken = excludeVenueId == null
                ? venueRepository.existsBySlugIgnoreCase(normalized)
                : venueRepository.existsBySlugIgnoreCaseAndIdNot(normalized, excludeVenueId);
        return new SlugCheckResponse(normalized, true, !taken);
    }

    @Transactional(readOnly = true)
    public VenueBankAccountResponse getBankAccount(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        Venue venue = requireVenueInTenant(venueId, validTenantId);
        return VenueBankAccountResponse.from(venue);
    }

    @Transactional
    public VenueBankAccountResponse updateBankAccount(
            UUID tenantId,
            UUID venueId,
            UpdateVenueBankAccountRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Venue venue = requireVenueInTenant(venueId, validTenantId);

        if (request.version() != null && !Objects.equals(request.version(), venue.getVersion())) {
            throw new AppException(ErrorCode.CONCURRENT_MODIFICATION);
        }

        String normalizedBin = normalizeBankBin(request.bankBin());
        String normalizedAccountNo = normalizeBankAccountNo(request.bankAccountNo());
        String normalizedAccountName = normalizeBankAccountName(request.bankAccountName());

        venue.setBankBin(normalizedBin);
        venue.setBankAccountNo(normalizedAccountNo);
        venue.setBankAccountName(normalizedAccountName);

        Venue saved = venueRepository.saveAndFlush(venue);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("venueName", saved.getName());
        detail.put("bankBin", normalizedBin);
        detail.put("bankAccountNoMasked", AuditLogService.maskAccountNo(normalizedAccountNo));
        detail.put("bankAccountName", normalizedAccountName);
        auditLogService.record(validTenantId, "VENUE_BANK_ACCOUNT_UPDATED", "VENUE", saved.getId().toString(), detail);
        return VenueBankAccountResponse.from(saved);
    }

    @Transactional
    public VenueBankAccountResponse clearBankAccount(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        Venue venue = requireVenueInTenant(venueId, validTenantId);

        venue.setBankBin(null);
        venue.setBankAccountNo(null);
        venue.setBankAccountName(null);

        Venue saved = venueRepository.saveAndFlush(venue);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("venueName", saved.getName());
        auditLogService.record(validTenantId, "VENUE_BANK_ACCOUNT_CLEARED", "VENUE", saved.getId().toString(), detail);
        return VenueBankAccountResponse.from(saved);
    }

    private String normalizeBankBin(String rawBin) {
        String trimmed = trimToNull(rawBin);
        if (trimmed == null || !BANK_BIN_PATTERN.matcher(trimmed).matches()) {
            throw new AppException(
                    ErrorCode.INVALID_BANK_ACCOUNT,
                    "Mã BIN ngân hàng phải gồm đúng 6 chữ số (chuẩn Napas)"
            );
        }
        return trimmed;
    }

    private String normalizeBankAccountNo(String rawAccountNo) {
        if (rawAccountNo == null) {
            throw new AppException(ErrorCode.INVALID_BANK_ACCOUNT, "Số tài khoản ngân hàng không được để trống");
        }
        String compact = rawAccountNo.replaceAll("\\s+", "").trim();
        if (!BANK_ACCOUNT_NO_PATTERN.matcher(compact).matches()) {
            throw new AppException(
                    ErrorCode.INVALID_BANK_ACCOUNT,
                    "Số tài khoản ngân hàng phải gồm 4–32 ký tự chữ hoặc số"
            );
        }
        return compact.toUpperCase(Locale.ROOT);
    }

    private String normalizeBankAccountName(String rawAccountName) {
        String trimmed = trimToNull(rawAccountName);
        if (trimmed == null || trimmed.length() < 2 || trimmed.length() > 100) {
            throw new AppException(
                    ErrorCode.INVALID_BANK_ACCOUNT,
                    "Tên chủ tài khoản phải từ 2 đến 100 ký tự"
            );
        }
        return trimmed.replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private Venue requireVenueInTenant(UUID venueId, UUID tenantId) {
        return venueRepository.findByIdAndTenantId(venueId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
    }

    private String normalizeAndValidateSlug(String rawSlug) {
        String normalized = rawSlug == null ? "" : rawSlug.trim().toLowerCase();
        if (!isValidSlugFormat(normalized)) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Đường dẫn (slug) phải dài 3–60 ký tự, chỉ gồm chữ thường không dấu, số và dấu gạch ngang"
            );
        }
        return normalized;
    }

    private boolean isValidSlugFormat(String slug) {
        return slug.length() >= 3 && slug.length() <= 60 && SLUG_PATTERN.matcher(slug).matches();
    }

    private void validateCoordinates(BigDecimal latitude, BigDecimal longitude) {
        if ((latitude == null) != (longitude == null)) {
            throw new AppException(
                    ErrorCode.INVALID_COORDINATES,
                    "Vĩ độ và kinh độ phải được cung cấp đồng bộ cùng nhau"
            );
        }
        if (latitude != null) {
            boolean latValid = latitude.compareTo(MIN_LAT) >= 0 && latitude.compareTo(MAX_LAT) <= 0;
            boolean lngValid = longitude.compareTo(MIN_LNG) >= 0 && longitude.compareTo(MAX_LNG) <= 0;
            if (!latValid || !lngValid) {
                throw new AppException(ErrorCode.INVALID_COORDINATES);
            }
        }
    }

    private void validateOpeningHoursItems(List<OpeningHoursItemRequest> items) {
        Set<Short> seenDays = new HashSet<>();
        for (OpeningHoursItemRequest item : items) {
            if (item == null || item.dayOfWeek() == null || item.openTime() == null || item.closeTime() == null) {
                throw new AppException(ErrorCode.INVALID_OPENING_HOURS);
            }
            short day = item.dayOfWeek();
            if (day < 1 || day > 7) {
                throw new AppException(
                        ErrorCode.INVALID_OPENING_HOURS,
                        "Thứ trong tuần phải nằm trong khoảng 1 (Thứ 2) đến 7 (Chủ nhật)"
                );
            }
            if (!seenDays.add(day)) {
                throw new AppException(
                        ErrorCode.INVALID_OPENING_HOURS,
                        "Không được trùng lặp thứ trong tuần (" + day + ")"
                );
            }
            if (!item.openTime().isBefore(item.closeTime())) {
                throw new AppException(
                        ErrorCode.INVALID_OPENING_HOURS,
                        "Giờ mở cửa phải sớm hơn giờ đóng cửa cho thứ " + day
                );
            }
        }
    }

    private List<VenueOpeningHours> buildSortedOpeningHours(
            UUID tenantId,
            UUID venueId,
            List<OpeningHoursItemRequest> items
    ) {
        return items.stream()
                .sorted(Comparator.comparing(OpeningHoursItemRequest::dayOfWeek))
                .map(item -> VenueOpeningHours.builder()
                        .tenantId(tenantId)
                        .venueId(venueId)
                        .dayOfWeek(item.dayOfWeek())
                        .openTime(item.openTime())
                        .closeTime(item.closeTime())
                        .build())
                .toList();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizeEmail(String email) {
        String trimmed = trimToNull(email);
        return trimmed == null ? null : trimmed.toLowerCase();
    }

    private String resolveTimezone(String timezone) {
        String trimmed = trimToNull(timezone);
        return trimmed == null ? Venue.DEFAULT_TIMEZONE : trimmed;
    }
}
