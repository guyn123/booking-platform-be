package com.example.booking.booking.service;

import com.example.booking.booking.dto.*;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.discovery.util.VietnameseTextNormalizer;
import com.example.booking.media.dto.VenueImageResponse;
import com.example.booking.media.service.VenueImageService;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.dto.BookingPaymentSummary;
import com.example.booking.payment.dto.PaymentResponse;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ lịch sử vé đặt chỗ dành cho khách hàng đã đăng nhập ({@code /api/v1/my/bookings}):
 * cô lập tuyệt đối theo {@code customer_user_id}, nạp batch trạng thái thanh toán từ {@code v_booking_payment},
 * ảnh cơ sở và cho phép hủy đơn hợp lệ theo {@link BookingPolicy}.
 */
@Service
@RequiredArgsConstructor
public class CustomerBookingService {

    private static final Set<String> ALLOWED_TABS = Set.of("all", "upcoming", "past", "cancelled");
    private static final int MAX_PAGE_SIZE = 50;

    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    private final PaymentRepository paymentRepository;
    private final VenueImageService venueImageService;
    private final EmailOutboxRepository emailOutboxRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public CustomerBookingListResponse listMyBookings(
            UUID currentUserId,
            String rawTab,
            String q,
            int page,
            int size
    ) {
        if (currentUserId == null) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }
        String tab = normalizeTab(rawTab);
        if (page < 0) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Số trang không được nhỏ hơn 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Số kết quả mỗi trang phải từ 1 đến " + MAX_PAGE_SIZE
            );
        }

        Instant now = Instant.now(clock);
        List<Booking> allOwned = bookingRepository.findAllByCustomerUserIdOrderByStartAtDescCreatedAtDesc(currentUserId);
        List<Booking> visibleBookings = allOwned.stream()
                .filter(b -> isVisibleInHistory(b, now))
                .toList();

        if (visibleBookings.isEmpty()) {
            return new CustomerBookingListResponse(
                    List.of(),
                    new CustomerBookingCounts(0, 0, 0, 0),
                    page,
                    size,
                    0,
                    0
            );
        }

        // Batch-load all related metadata with zero N+1 queries
        List<UUID> bookingIds = visibleBookings.stream().map(Booking::getId).toList();
        Set<UUID> venueIds = visibleBookings.stream().map(Booking::getVenueId).collect(Collectors.toSet());
        Set<UUID> resourceIds = visibleBookings.stream().map(Booking::getResourceId).collect(Collectors.toSet());

        Map<UUID, Venue> venuesById = venueRepository.findAllById(venueIds).stream()
                .collect(Collectors.toMap(Venue::getId, Function.identity()));
        Map<UUID, Resource> resourcesById = resourceRepository.findAllById(resourceIds).stream()
                .collect(Collectors.toMap(Resource::getId, Function.identity()));

        Set<UUID> typeIds = resourcesById.values().stream()
                .map(Resource::getResourceTypeId)
                .collect(Collectors.toSet());
        Map<UUID, ResourceType> typesById = typeIds.isEmpty()
                ? Map.of()
                : resourceTypeRepository.findAllByIdIn(typeIds).stream()
                        .collect(Collectors.toMap(ResourceType::getId, Function.identity()));

        Map<UUID, Map<UUID, BookingPolicy>> policiesByVenueAndType = new HashMap<>();
        for (BookingPolicy policy : bookingPolicyRepository.findAllByVenueIdInOrderByCreatedAtAsc(venueIds)) {
            policiesByVenueAndType
                    .computeIfAbsent(policy.getVenueId(), k -> new HashMap<>())
                    .putIfAbsent(policy.getResourceTypeId(), policy);
        }

        Map<UUID, BookingPaymentSummary> paymentSummaries = bookingPaymentSummaryRepository
                .findByBookingIds(bookingIds);
        Map<UUID, List<VenueImageResponse>> imagesByVenueId = venueImageService
                .listPublicImagesByVenueIds(venueIds);

        String normalizedQ = VietnameseTextNormalizer.normalize(q);

        long countAll = 0;
        long countUpcoming = 0;
        long countPast = 0;
        long countCancelled = 0;

        List<CategorizedItem> filteredItems = new ArrayList<>();

        for (Booking booking : visibleBookings) {
            Venue venue = venuesById.get(booking.getVenueId());
            Resource resource = resourcesById.get(booking.getResourceId());
            if (venue == null || resource == null) {
                continue;
            }
            ResourceType resourceType = typesById.get(resource.getResourceTypeId());
            BookingPolicy policy = policiesByVenueAndType
                    .getOrDefault(venue.getId(), Map.of())
                    .get(resource.getResourceTypeId());
            BookingPaymentSummary paymentSummary = paymentSummaries.getOrDefault(
                    booking.getId(),
                    BookingPaymentSummary.defaultFor(booking.getId(), booking.getPriceTotal())
            );
            String coverImageUrl = pickCoverImageUrl(imagesByVenueId.get(venue.getId()));

            CustomerBookingItemResponse item = toListItem(
                    booking, venue, resource, resourceType, policy, paymentSummary, coverImageUrl, now
            );

            if (!matchesKeyword(item, normalizedQ)) {
                continue;
            }

            Bucket bucket = classifyBucket(booking, now);
            countAll++;
            switch (bucket) {
                case UPCOMING -> countUpcoming++;
                case PAST -> countPast++;
                case CANCELLED -> countCancelled++;
            }

            if (matchesTab(bucket, tab)) {
                filteredItems.add(new CategorizedItem(item, bucket));
            }
        }

        filteredItems.sort(buildComparator(tab));

        long totalItems = filteredItems.size();
        int totalPages = totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / size);
        int fromIndex = Math.min(page * size, filteredItems.size());
        int toIndex = Math.min(fromIndex + size, filteredItems.size());

        List<CustomerBookingItemResponse> pageItems = filteredItems.subList(fromIndex, toIndex).stream()
                .map(CategorizedItem::item)
                .toList();

        return new CustomerBookingListResponse(
                pageItems,
                new CustomerBookingCounts(countAll, countUpcoming, countPast, countCancelled),
                page,
                size,
                totalItems,
                totalPages
        );
    }

    @Transactional(readOnly = true)
    public CustomerBookingDetailResponse getMyBookingDetail(UUID currentUserId, UUID bookingId) {
        if (currentUserId == null) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }
        Booking booking = bookingRepository.findByIdAndCustomerUserId(bookingId, currentUserId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        return buildDetailResponse(booking, Instant.now(clock));
    }

    @Transactional
    public CustomerBookingDetailResponse cancelMyBooking(
            UUID currentUserId,
            UUID bookingId,
            CancelPublicBookingRequest request
    ) {
        if (currentUserId == null) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }
        Booking booking = bookingRepository.findByIdAndCustomerUserIdForUpdate(bookingId, currentUserId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new AppException(ErrorCode.BOOKING_ALREADY_CANCELLED);
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS, "Đơn đặt chỗ không ở trạng thái có thể hủy");
        }
        if (booking.getCheckedInAt() != null) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS, "Đơn đã check-in tại sân không thể tự hủy");
        }

        Venue venue = venueRepository.findById(booking.getVenueId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        Resource resource = resourceRepository.findById(booking.getResourceId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(
                        booking.getVenueId(), resource.getResourceTypeId(), booking.getTenantId()
                )
                .orElse(null);

        Instant now = Instant.now(clock);
        int freeCancelHours = policy == null
                ? BookingPolicy.DEFAULT_FREE_CANCEL_HOURS
                : policy.getFreeCancelHours();
        Instant freeCancelDeadline = booking.getStartAt().minus(Duration.ofHours(freeCancelHours));

        if (now.isAfter(freeCancelDeadline)) {
            throw new AppException(
                    ErrorCode.CANCELLATION_DEADLINE_PASSED,
                    String.format(
                            "Đã quá thời hạn hủy miễn phí trước %d giờ. Vui lòng liên hệ cơ sở để được hỗ trợ.",
                            freeCancelHours
                    )
            );
        }

        String reason = request == null ? null : trimToNull(request.reason());
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now);
        booking.setCancelledBy(CancelledBy.CUSTOMER);
        booking.setCancelReason(reason);

        Booking saved = bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("cancelledBy", CancelledBy.CUSTOMER.name());
        detail.put("cancelledAt", now.toString());
        detail.put("channel", "MY_BOOKINGS");
        if (reason != null) {
            detail.put("reason", reason);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(saved.getTenantId())
                .bookingId(saved.getId())
                .eventType("BOOKING_CANCELLED")
                .fromStatus(BookingStatus.CONFIRMED.name())
                .toStatus(BookingStatus.CANCELLED.name())
                .actorType(BookingActorType.CUSTOMER)
                .actorUserId(currentUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        if (saved.getGuestEmail() != null && !saved.getGuestEmail().isBlank()) {
            enqueueCancelEmail(saved, venue, resource, saved.getGuestEmail(), now);
        }

        return buildDetailResponse(saved, now);
    }

    private CustomerBookingDetailResponse buildDetailResponse(Booking booking, Instant now) {
        Venue venue = venueRepository.findById(booking.getVenueId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        Resource resource = resourceRepository.findById(booking.getResourceId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        ResourceType resourceType = resourceTypeRepository.findById(resource.getResourceTypeId()).orElse(null);
        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(
                        booking.getVenueId(), resource.getResourceTypeId(), booking.getTenantId()
                )
                .orElse(null);

        BookingPaymentSummary paymentSummary = bookingPaymentSummaryRepository.findByBookingId(booking.getId())
                .orElseGet(() -> BookingPaymentSummary.defaultFor(booking.getId(), booking.getPriceTotal()));

        List<PaymentResponse> payments = paymentRepository.findAllByBookingIdOrderByCreatedAtDesc(booking.getId())
                .stream()
                .map(p -> PaymentResponse.from(p, booking.getCode(), false))
                .toList();

        String coverImageUrl = pickCoverImageUrl(venueImageService.listPublicImagesForVenue(venue.getId()));

        ZoneId venueZone = resolveZone(venue);
        ZonedDateTime startZdt = booking.getStartAt().atZone(venueZone);
        ZonedDateTime endZdt = booking.getEndAt().atZone(venueZone);
        long durationMinutes = Duration.between(booking.getStartAt(), booking.getEndAt()).toMinutes();

        int freeCancelHours = policy == null
                ? BookingPolicy.DEFAULT_FREE_CANCEL_HOURS
                : policy.getFreeCancelHours();
        Instant freeCancelDeadline = booking.getStartAt().minus(Duration.ofHours(freeCancelHours));
        boolean freeCancelEligible = !now.isAfter(freeCancelDeadline);
        boolean canCancel = booking.getStatus() == BookingStatus.CONFIRMED
                && booking.getCheckedInAt() == null
                && freeCancelEligible;

        PublicBookingDetailResponse detail = new PublicBookingDetailResponse(
                booking.getId(),
                booking.getCode(),
                booking.getStatus(),
                booking.getSource(),
                venue.getId(),
                venue.getSlug(),
                venue.getName(),
                formatVenueAddress(venue),
                venue.getPhone(),
                venue.getTimezone(),
                resource.getId(),
                resource.getName(),
                resourceType == null ? null : resourceType.getName(),
                startZdt.toLocalDate(),
                startZdt.toLocalTime(),
                endZdt.toLocalTime(),
                booking.getStartAt(),
                booking.getEndAt(),
                durationMinutes,
                booking.getGuestName(),
                booking.getGuestPhone(),
                booking.getGuestEmail(),
                booking.getParticipants(),
                booking.getPurpose(),
                booking.getNote(),
                booking.getPriceTotal(),
                booking.getDepositRequired(),
                paymentSummary.netPaid(),
                paymentSummary.paymentStatus(),
                booking.getPriceBreakdown() == null ? List.of() : booking.getPriceBreakdown(),
                booking.getConfirmedAt(),
                booking.getCheckedInAt(),
                booking.getCancelledAt(),
                booking.getCancelledBy(),
                booking.getCancelReason(),
                freeCancelHours,
                freeCancelDeadline,
                canCancel,
                freeCancelEligible,
                booking.getCreatedAt()
        );

        long remaining = Math.max(0L, booking.getPriceTotal() - paymentSummary.netPaid());
        return new CustomerBookingDetailResponse(detail, coverImageUrl, remaining, payments);
    }

    private CustomerBookingItemResponse toListItem(
            Booking booking,
            Venue venue,
            Resource resource,
            ResourceType resourceType,
            BookingPolicy policy,
            BookingPaymentSummary paymentSummary,
            String coverImageUrl,
            Instant now
    ) {
        ZoneId venueZone = resolveZone(venue);
        ZonedDateTime startZdt = booking.getStartAt().atZone(venueZone);
        ZonedDateTime endZdt = booking.getEndAt().atZone(venueZone);
        long durationMinutes = Duration.between(booking.getStartAt(), booking.getEndAt()).toMinutes();

        int freeCancelHours = policy == null
                ? BookingPolicy.DEFAULT_FREE_CANCEL_HOURS
                : policy.getFreeCancelHours();
        Instant freeCancelDeadline = booking.getStartAt().minus(Duration.ofHours(freeCancelHours));
        boolean freeCancelEligible = !now.isAfter(freeCancelDeadline);
        boolean canCancel = booking.getStatus() == BookingStatus.CONFIRMED
                && booking.getCheckedInAt() == null
                && freeCancelEligible;
        long remainingAmount = Math.max(0L, booking.getPriceTotal() - paymentSummary.netPaid());

        return new CustomerBookingItemResponse(
                booking.getId(),
                booking.getCode(),
                booking.getStatus(),
                booking.getSource(),
                venue.getId(),
                venue.getSlug(),
                venue.getName(),
                formatVenueAddress(venue),
                venue.getPhone(),
                coverImageUrl,
                venue.getTimezone(),
                resource.getId(),
                resource.getName(),
                resourceType == null ? null : resourceType.getName(),
                startZdt.toLocalDate(),
                startZdt.toLocalTime(),
                endZdt.toLocalTime(),
                booking.getStartAt(),
                booking.getEndAt(),
                durationMinutes,
                booking.getPriceTotal(),
                booking.getDepositRequired(),
                paymentSummary.netPaid(),
                remainingAmount,
                paymentSummary.paymentStatus(),
                booking.getConfirmedAt(),
                booking.getCheckedInAt(),
                booking.getCancelledAt(),
                booking.getCancelledBy(),
                booking.getCancelReason(),
                freeCancelHours,
                freeCancelDeadline,
                canCancel,
                freeCancelEligible,
                booking.getCreatedAt()
        );
    }

    private static boolean isVisibleInHistory(Booking booking, Instant now) {
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            return false;
        }
        if (booking.getStatus() == BookingStatus.HELD) {
            return booking.getHoldExpiresAt() != null && booking.getHoldExpiresAt().isAfter(now);
        }
        if (booking.getStatus() == BookingStatus.CANCELLED && booking.getConfirmedAt() == null) {
            return false;
        }
        return true;
    }

    private static Bucket classifyBucket(Booking booking, Instant now) {
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return Bucket.CANCELLED;
        }
        if (booking.getStatus() == BookingStatus.COMPLETED || booking.getStatus() == BookingStatus.NO_SHOW) {
            return Bucket.PAST;
        }
        if (booking.getStatus() == BookingStatus.HELD) {
            return Bucket.UPCOMING;
        }
        return booking.getEndAt().isAfter(now) ? Bucket.UPCOMING : Bucket.PAST;
    }

    private static boolean matchesTab(Bucket bucket, String tab) {
        return switch (tab) {
            case "upcoming" -> bucket == Bucket.UPCOMING;
            case "past" -> bucket == Bucket.PAST;
            case "cancelled" -> bucket == Bucket.CANCELLED;
            default -> true;
        };
    }

    private static Comparator<CategorizedItem> buildComparator(String tab) {
        if ("upcoming".equals(tab)) {
            return Comparator.comparing(c -> c.item().startAt());
        }
        if ("cancelled".equals(tab)) {
            return Comparator.comparing(
                    (CategorizedItem c) -> c.item().cancelledAt() != null ? c.item().cancelledAt() : c.item().startAt(),
                    Comparator.reverseOrder()
            );
        }
        if ("past".equals(tab)) {
            return Comparator.comparing((CategorizedItem c) -> c.item().startAt(), Comparator.reverseOrder());
        }
        // "all": upcoming bookings (soonest first) above past & cancelled (newest first)
        return (a, b) -> {
            boolean aUpcoming = a.bucket() == Bucket.UPCOMING;
            boolean bUpcoming = b.bucket() == Bucket.UPCOMING;
            if (aUpcoming != bUpcoming) {
                return aUpcoming ? -1 : 1;
            }
            if (aUpcoming) {
                return a.item().startAt().compareTo(b.item().startAt());
            }
            return b.item().startAt().compareTo(a.item().startAt());
        };
    }

    private static boolean matchesKeyword(CustomerBookingItemResponse item, String normalizedQ) {
        if (normalizedQ.isEmpty()) {
            return true;
        }
        return VietnameseTextNormalizer.containsNormalized(item.code(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(item.venueName(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(item.venueAddress(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(item.resourceName(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(item.resourceTypeName(), normalizedQ);
    }

    private static String normalizeTab(String rawTab) {
        if (rawTab == null || rawTab.isBlank()) {
            return "all";
        }
        String normalized = rawTab.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_TABS.contains(normalized)) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Trạng thái tab không hợp lệ (hỗ trợ: all, upcoming, past, cancelled)"
            );
        }
        return normalized;
    }

    private static String pickCoverImageUrl(List<VenueImageResponse> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        return images.stream()
                .filter(img -> img.resourceId() == null)
                .findFirst()
                .orElse(images.get(0))
                .url();
    }

    private void enqueueCancelEmail(
            Booking booking,
            Venue venue,
            Resource resource,
            String toEmail,
            Instant now
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bookingId", booking.getId().toString());
        payload.put("code", booking.getCode());
        payload.put("venueName", venue.getName());
        payload.put("resourceName", resource.getName());
        payload.put("startAt", booking.getStartAt().toString());
        payload.put("endAt", booking.getEndAt().toString());
        payload.put("priceTotal", booking.getPriceTotal());

        emailOutboxRepository.save(EmailOutbox.builder()
                .tenantId(booking.getTenantId())
                .toEmail(toEmail)
                .template("BOOKING_CANCELLED")
                .subject(String.format("[ĐặtChỗ] Đã hủy đơn đặt chỗ %s tại %s", booking.getCode(), venue.getName()))
                .payload(payload)
                .status(EmailStatus.PENDING)
                .nextAttemptAt(now)
                .createdAt(now)
                .build());
    }

    private static String formatVenueAddress(Venue venue) {
        List<String> parts = new ArrayList<>();
        if (trimToNull(venue.getAddress()) != null) parts.add(venue.getAddress().trim());
        if (trimToNull(venue.getWard()) != null) parts.add(venue.getWard().trim());
        if (trimToNull(venue.getDistrict()) != null) parts.add(venue.getDistrict().trim());
        if (trimToNull(venue.getCity()) != null) parts.add(venue.getCity().trim());
        return String.join(", ", parts);
    }

    private static ZoneId resolveZone(Venue venue) {
        String tz = venue.getTimezone();
        if (tz == null || tz.isBlank()) {
            return ZoneId.of(Venue.DEFAULT_TIMEZONE);
        }
        try {
            return ZoneId.of(tz);
        } catch (DateTimeException ex) {
            return ZoneId.of(Venue.DEFAULT_TIMEZONE);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private enum Bucket {
        UPCOMING, PAST, CANCELLED
    }

    private record CategorizedItem(CustomerBookingItemResponse item, Bucket bucket) {
    }
}
