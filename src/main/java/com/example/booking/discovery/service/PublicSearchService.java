package com.example.booking.discovery.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.discovery.dto.*;
import com.example.booking.discovery.util.VietnameseTextNormalizer;
import com.example.booking.media.dto.VenueImageResponse;
import com.example.booking.media.service.VenueImageService;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.dto.AvailabilitySlotResponse;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import com.example.booking.venue.service.AvailabilitySlotBuilder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ tìm kiếm và khám phá đa cơ sở công khai ({@code /api/v1/public/search}),
 * hỗ trợ lọc khu vực không dấu, danh mục, thuộc tính động {@code filter_schema} và kiểm tra khung giờ trống thực tế.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicSearchService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of(Venue.DEFAULT_TIMEZONE);
    private static final DateTimeFormatter TIME_HM_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern DYNAMIC_KEY_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,50}$");
    private static final Set<String> ALLOWED_SORTS = Set.of(
            "featured", "price_asc", "price_desc", "availability", "name"
    );
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_QUICK_SLOTS = 4;
    private static final int MAX_HIGHLIGHT_TAGS = 3;

    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final VenueOpeningHoursRepository openingHoursRepository;
    private final PricingRuleRepository pricingRuleRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final BookingRepository bookingRepository;
    private final VenueImageService venueImageService;
    private final AvailabilitySlotBuilder availabilitySlotBuilder;
    private final Clock clock;

    public PublicSearchFiltersResponse getSearchFilters() {
        List<Venue> activeVenues = venueRepository.findAllActivePublicVenues();
        List<PublicSearchCityFilterOption> cities = buildCityFilterOptions(activeVenues);

        List<ResourceType> systemTypes = resourceTypeRepository
                .findAllByTenantIdIsNullAndActiveTrueOrderBySortOrderAscNameAsc();

        List<Resource> activeResources = activeVenues.isEmpty()
                ? List.of()
                : resourceRepository.findAllByVenueIdInAndActiveTrueOrderBySortOrderAscNameAsc(
                        activeVenues.stream().map(Venue::getId).toList()
                );

        Map<UUID, ResourceType> allTypesById = new LinkedHashMap<>();
        for (ResourceType rt : systemTypes) {
            allTypesById.put(rt.getId(), rt);
        }

        Set<UUID> missingTypeIds = activeResources.stream()
                .map(Resource::getResourceTypeId)
                .filter(id -> !allTypesById.containsKey(id))
                .collect(Collectors.toSet());

        if (!missingTypeIds.isEmpty()) {
            resourceTypeRepository.findAllByIdIn(missingTypeIds).stream()
                    .filter(ResourceType::isActive)
                    .sorted(Comparator.comparingInt(ResourceType::getSortOrder).thenComparing(ResourceType::getName))
                    .forEach(rt -> allTypesById.put(rt.getId(), rt));
        }

        Map<String, Set<UUID>> venueIdsByTypeCode = new LinkedHashMap<>();
        Map<String, List<Resource>> resourcesByTypeCode = new LinkedHashMap<>();
        for (Resource res : activeResources) {
            ResourceType type = allTypesById.get(res.getResourceTypeId());
            if (type == null || type.getCode() == null) {
                continue;
            }
            String codeKey = type.getCode().toUpperCase(Locale.ROOT);
            venueIdsByTypeCode.computeIfAbsent(codeKey, k -> new LinkedHashSet<>()).add(res.getVenueId());
            resourcesByTypeCode.computeIfAbsent(codeKey, k -> new ArrayList<>()).add(res);
        }

        // Deduplicate by uppercase code (prefer system type with tenantId == null)
        Map<String, ResourceType> canonicalTypeByCode = new LinkedHashMap<>();
        for (ResourceType rt : allTypesById.values()) {
            if (rt.getCode() == null || rt.getCode().isBlank()) {
                continue;
            }
            String codeKey = rt.getCode().toUpperCase(Locale.ROOT);
            ResourceType existing = canonicalTypeByCode.get(codeKey);
            if (existing == null || (existing.getTenantId() != null && rt.getTenantId() == null)) {
                canonicalTypeByCode.put(codeKey, rt);
            }
        }

        List<PublicSearchResourceTypeOption> resourceTypeOptions = canonicalTypeByCode.values().stream()
                .sorted(Comparator.comparingInt(ResourceType::getSortOrder).thenComparing(ResourceType::getName))
                .map(rt -> {
                    String codeKey = rt.getCode().toUpperCase(Locale.ROOT);
                    int venueCount = venueIdsByTypeCode.getOrDefault(codeKey, Set.of()).size();
                    List<Resource> typeResources = resourcesByTypeCode.getOrDefault(codeKey, List.of());
                    List<PublicDynamicFilterField> filters = buildEnrichedFilterFields(rt, typeResources);
                    return new PublicSearchResourceTypeOption(
                            rt.getId(),
                            rt.getCode(),
                            rt.getName(),
                            rt.getCategory(),
                            rt.getIcon(),
                            rt.getSlotMinutes(),
                            venueCount,
                            filters
                    );
                })
                .toList();

        List<PublicSearchCategoryOption> categories = List.of(
                new PublicSearchCategoryOption(ResourceCategory.THE_THAO, "Thể thao"),
                new PublicSearchCategoryOption(ResourceCategory.HOC_TAP, "Học tập")
        );

        return new PublicSearchFiltersResponse(cities, categories, resourceTypeOptions);
    }

    public PublicVenueSearchResponse searchVenues(PublicVenueSearchQuery query) {
        ValidatedQuery validated = validateQuery(query);
        Instant now = Instant.now(clock);
        LocalDate searchDate = validated.date() != null
                ? validated.date()
                : now.atZone(DEFAULT_ZONE).toLocalDate();

        List<Venue> activeVenues = venueRepository.findAllActivePublicVenues();
        if (activeVenues.isEmpty()) {
            return emptyResponse(searchDate, validated.page(), validated.size());
        }

        List<Venue> locationMatchedVenues = activeVenues.stream()
                .filter(v -> matchesLocation(v, validated.normalizedCity(), validated.normalizedDistrict()))
                .toList();

        if (locationMatchedVenues.isEmpty()) {
            return emptyResponse(searchDate, validated.page(), validated.size());
        }

        List<UUID> venueIds = locationMatchedVenues.stream().map(Venue::getId).toList();

        List<Resource> allResources = resourceRepository
                .findAllByVenueIdInAndActiveTrueOrderBySortOrderAscNameAsc(venueIds);
        Map<UUID, List<Resource>> resourcesByVenueId = allResources.stream()
                .collect(Collectors.groupingBy(Resource::getVenueId, LinkedHashMap::new, Collectors.toList()));

        Set<UUID> typeIds = allResources.stream()
                .map(Resource::getResourceTypeId)
                .collect(Collectors.toSet());
        Map<UUID, ResourceType> resourceTypesById = typeIds.isEmpty()
                ? Map.of()
                : resourceTypeRepository.findAllByIdIn(typeIds).stream()
                        .collect(Collectors.toMap(ResourceType::getId, Function.identity()));

        validateDynamicFilterValues(validated.dynamicFilters(), resourceTypesById.values());

        Map<UUID, List<VenueOpeningHours>> openingHoursByVenueId = openingHoursRepository
                .findAllByVenueIdInOrderByDayOfWeekAsc(venueIds)
                .stream()
                .collect(Collectors.groupingBy(VenueOpeningHours::getVenueId));

        Map<UUID, List<PricingRule>> pricingRulesByVenueId = pricingRuleRepository
                .findAllByVenueIdInAndActiveTrue(venueIds)
                .stream()
                .collect(Collectors.groupingBy(PricingRule::getVenueId));

        Map<UUID, Map<UUID, BookingPolicy>> policiesByVenueAndType = new HashMap<>();
        for (BookingPolicy policy : bookingPolicyRepository.findAllByVenueIdInOrderByCreatedAtAsc(venueIds)) {
            policiesByVenueAndType
                    .computeIfAbsent(policy.getVenueId(), k -> new HashMap<>())
                    .putIfAbsent(policy.getResourceTypeId(), policy);
        }

        Instant globalRangeStart = searchDate.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant globalRangeEnd = searchDate.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant();
        Map<UUID, List<Booking>> bookingsByResourceId = bookingRepository
                .findOccupyingBookingsForVenues(
                        venueIds,
                        globalRangeStart,
                        globalRangeEnd,
                        AvailabilitySlotBuilder.CONFIRMED_BLOCKING_STATUSES,
                        now
                )
                .stream()
                .collect(Collectors.groupingBy(Booking::getResourceId));

        Map<UUID, List<VenueImageResponse>> imagesByVenueId = venueImageService
                .listPublicImagesByVenueIds(venueIds);

        short dayOfWeek = (short) searchDate.getDayOfWeek().getValue();
        boolean hasResourceFilter = validated.hasResourceFilter();
        boolean requiresAvailable = validated.onlyAvailable()
                || validated.startTime() != null
                || validated.endTime() != null;

        List<ScoredVenueCard> matchedCards = new ArrayList<>();

        for (Venue venue : locationMatchedVenues) {
            List<Resource> venueResources = resourcesByVenueId.getOrDefault(venue.getId(), List.of());
            List<Resource> matchedResources = venueResources.stream()
                    .filter(r -> matchesResourceFilters(r, resourceTypesById.get(r.getResourceTypeId()), validated))
                    .toList();

            if (hasResourceFilter && matchedResources.isEmpty()) {
                continue;
            }

            if (!matchesKeyword(venue, matchedResources, resourceTypesById, validated.normalizedQ())) {
                continue;
            }

            VenueOpeningHours dayHours = openingHoursByVenueId
                    .getOrDefault(venue.getId(), List.of())
                    .stream()
                    .filter(h -> h.getDayOfWeek() == dayOfWeek)
                    .findFirst()
                    .orElse(null);

            ZoneId venueZone = resolveZone(venue);
            List<PricingRule> venueRules = pricingRulesByVenueId.getOrDefault(venue.getId(), List.of());
            Map<UUID, BookingPolicy> venuePolicies = policiesByVenueAndType.getOrDefault(venue.getId(), Map.of());

            int availableSlotCount = 0;
            TreeSet<LocalTime> quickSlotTimes = new TreeSet<>();

            if (dayHours != null && !matchedResources.isEmpty()) {
                for (Resource res : matchedResources) {
                    ResourceType type = resourceTypesById.get(res.getResourceTypeId());
                    if (type == null) {
                        continue;
                    }
                    List<AvailabilitySlotResponse> slots = availabilitySlotBuilder.buildSlots(
                            res,
                            type.getSlotMinutes(),
                            searchDate,
                            dayHours.getOpenTime(),
                            dayHours.getCloseTime(),
                            venueZone,
                            now,
                            bookingsByResourceId.getOrDefault(res.getId(), List.of()),
                            venueRules,
                            venuePolicies.get(type.getId())
                    );

                    for (AvailabilitySlotResponse slot : slots) {
                        if (!slot.bookable()) {
                            continue;
                        }
                        if (!matchesTimeWindow(slot, validated.startTime(), validated.endTime())) {
                            continue;
                        }
                        availableSlotCount++;
                        quickSlotTimes.add(slot.startTime());
                    }
                }
            }

            if (requiresAvailable && availableSlotCount == 0) {
                continue;
            }

            List<Resource> pricingScope = matchedResources.isEmpty() ? venueResources : matchedResources;
            PriceRange priceRange = computeVenuePriceRange(pricingScope, venueRules, searchDate);

            List<VenueImageResponse> venueImages = imagesByVenueId.getOrDefault(venue.getId(), List.of());
            VenueImageResponse coverImage = pickCoverImage(venueImages);

            LinkedHashSet<ResourceCategory> categories = new LinkedHashSet<>();
            LinkedHashSet<String> typeCodes = new LinkedHashSet<>();
            LinkedHashSet<String> typeNames = new LinkedHashSet<>();
            for (Resource res : venueResources) {
                ResourceType type = resourceTypesById.get(res.getResourceTypeId());
                if (type != null) {
                    categories.add(type.getCategory());
                    if (type.getCode() != null) {
                        typeCodes.add(type.getCode());
                    }
                    if (type.getName() != null) {
                        typeNames.add(type.getName());
                    }
                }
            }

            List<String> quickSlots = quickSlotTimes.stream()
                    .limit(MAX_QUICK_SLOTS)
                    .map(t -> t.format(TIME_HM_FORMATTER))
                    .toList();

            List<String> highlightTags = extractHighlightTags(pricingScope, resourceTypesById);

            PublicVenueCardResponse card = new PublicVenueCardResponse(
                    venue.getId(),
                    venue.getSlug(),
                    venue.getName(),
                    venue.getDescription(),
                    venue.getAddress(),
                    venue.getWard(),
                    venue.getDistrict(),
                    venue.getCity(),
                    venue.getPhone(),
                    venue.getTimezone(),
                    coverImage == null ? null : coverImage.url(),
                    coverImage == null ? null : coverImage.altText(),
                    venueImages.size(),
                    new ArrayList<>(categories),
                    new ArrayList<>(typeCodes),
                    new ArrayList<>(typeNames),
                    venueResources.size(),
                    matchedResources.size(),
                    priceRange.min(),
                    priceRange.max(),
                    dayHours != null,
                    dayHours == null ? null : dayHours.getOpenTime(),
                    dayHours == null ? null : dayHours.getCloseTime(),
                    availableSlotCount,
                    quickSlots,
                    highlightTags
            );

            matchedCards.add(new ScoredVenueCard(card, venue.getCreatedAt()));
        }

        matchedCards.sort(buildComparator(validated.sort()));

        long totalItems = matchedCards.size();
        int totalPages = totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / validated.size());
        int fromIndex = Math.min(validated.page() * validated.size(), matchedCards.size());
        int toIndex = Math.min(fromIndex + validated.size(), matchedCards.size());

        List<PublicVenueCardResponse> pageItems = matchedCards.subList(fromIndex, toIndex)
                .stream()
                .map(ScoredVenueCard::card)
                .toList();

        return new PublicVenueSearchResponse(
                searchDate,
                pageItems,
                validated.page(),
                validated.size(),
                totalItems,
                totalPages
        );
    }

    private ValidatedQuery validateQuery(PublicVenueSearchQuery raw) {
        if (raw == null) {
            return new ValidatedQuery("", "", "", null, null, null, null, null, null, false, null, Map.of(), "featured", 0, 12);
        }

        if (raw.page() < 0) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Số trang không được nhỏ hơn 0");
        }
        if (raw.size() < 1 || raw.size() > MAX_PAGE_SIZE) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Số kết quả mỗi trang phải từ 1 đến " + MAX_PAGE_SIZE
            );
        }
        if (raw.startTime() != null && raw.endTime() != null && !raw.startTime().isBefore(raw.endTime())) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Giờ bắt đầu phải nhỏ hơn giờ kết thúc");
        }

        Integer effectiveMinCapacity = raw.minCapacity();
        if (effectiveMinCapacity != null && effectiveMinCapacity < 1) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Sức chứa tối thiểu phải lớn hơn 0");
        }

        String sort = (raw.sort() == null || raw.sort().isBlank())
                ? "featured"
                : raw.sort().trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_SORTS.contains(sort)) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Giá trị sắp xếp không hợp lệ (hỗ trợ: featured, price_asc, price_desc, availability, name)"
            );
        }

        Map<String, String> cleanedDynamic = new LinkedHashMap<>();
        if (raw.dynamicFilters() != null) {
            for (Map.Entry<String, String> entry : raw.dynamicFilters().entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().trim();
                String val = entry.getValue() == null ? "" : entry.getValue().trim();
                if (val.isEmpty()) {
                    continue;
                }
                if (!DYNAMIC_KEY_PATTERN.matcher(key).matches()) {
                    throw new AppException(ErrorCode.VALIDATION_ERROR, "Tên bộ lọc động không hợp lệ: " + key);
                }
                if ("capacity".equalsIgnoreCase(key)) {
                    int parsed = parsePositiveInt(val, "Sức chứa tối thiểu phải là số nguyên dương");
                    effectiveMinCapacity = effectiveMinCapacity == null ? parsed : Math.max(effectiveMinCapacity, parsed);
                } else {
                    cleanedDynamic.put(key, val);
                }
            }
        }

        String resourceTypeCode = (raw.resourceTypeCode() == null || raw.resourceTypeCode().isBlank())
                ? null
                : raw.resourceTypeCode().trim();

        return new ValidatedQuery(
                VietnameseTextNormalizer.normalize(raw.q()),
                VietnameseTextNormalizer.normalize(raw.city()),
                VietnameseTextNormalizer.normalize(raw.district()),
                raw.category(),
                resourceTypeCode,
                raw.resourceTypeId(),
                raw.date(),
                raw.startTime(),
                raw.endTime(),
                raw.onlyAvailable(),
                effectiveMinCapacity,
                cleanedDynamic,
                sort,
                raw.page(),
                raw.size()
        );
    }

    private void validateDynamicFilterValues(Map<String, String> dynamicFilters, Collection<ResourceType> loadedTypes) {
        if (dynamicFilters.isEmpty()) {
            return;
        }
        Map<String, String> knownFilterTypesByKey = new HashMap<>();
        for (ResourceType rt : loadedTypes) {
            if (rt.getFilterSchema() == null) {
                continue;
            }
            for (Map<String, Object> field : rt.getFilterSchema()) {
                String key = stringField(field, "key");
                String type = stringField(field, "type");
                if (!key.isEmpty() && !type.isEmpty()) {
                    knownFilterTypesByKey.putIfAbsent(key, type);
                }
            }
        }

        for (Map.Entry<String, String> entry : dynamicFilters.entrySet()) {
            String filterType = knownFilterTypesByKey.get(entry.getKey());
            if ("number_min".equalsIgnoreCase(filterType)) {
                parsePositiveInt(entry.getValue(), "Giá trị bộ lọc " + entry.getKey() + " phải là số nguyên dương");
            } else if ("boolean".equalsIgnoreCase(filterType)) {
                String lower = entry.getValue().toLowerCase(Locale.ROOT);
                if (!"true".equals(lower) && !"false".equals(lower)) {
                    throw new AppException(
                            ErrorCode.VALIDATION_ERROR,
                            "Giá trị bộ lọc " + entry.getKey() + " phải là true hoặc false"
                    );
                }
            }
        }
    }

    private List<PublicSearchCityFilterOption> buildCityFilterOptions(List<Venue> activeVenues) {
        Map<String, CityAccumulator> byNormalizedCity = new LinkedHashMap<>();

        for (Venue venue : activeVenues) {
            String normCity = VietnameseTextNormalizer.normalize(venue.getCity());
            if (normCity.isEmpty()) {
                continue;
            }
            CityAccumulator acc = byNormalizedCity.computeIfAbsent(normCity, k -> new CityAccumulator());
            acc.displayCity = VietnameseTextNormalizer.preferDisplayLabel(acc.displayCity, venue.getCity());
            acc.venueCount++;

            String subArea = (venue.getDistrict() != null && !venue.getDistrict().isBlank())
                    ? venue.getDistrict().trim()
                    : (venue.getWard() != null && !venue.getWard().isBlank() ? venue.getWard().trim() : null);
            String normSubArea = VietnameseTextNormalizer.normalize(subArea);
            if (!normSubArea.isEmpty()) {
                acc.districts.merge(
                        normSubArea,
                        subArea,
                        VietnameseTextNormalizer::preferDisplayLabel
                );
            }
        }

        return byNormalizedCity.values().stream()
                .sorted(Comparator
                        .comparingInt((CityAccumulator a) -> a.venueCount).reversed()
                        .thenComparing(a -> VietnameseTextNormalizer.normalize(a.displayCity)))
                .map(acc -> new PublicSearchCityFilterOption(
                        acc.displayCity,
                        acc.venueCount,
                        acc.districts.values().stream()
                                .sorted(Comparator.comparing(VietnameseTextNormalizer::normalize))
                                .toList()
                ))
                .toList();
    }

    private List<PublicDynamicFilterField> buildEnrichedFilterFields(ResourceType rt, List<Resource> typeResources) {
        List<Map<String, Object>> filterSchema = rt.getFilterSchema();
        if (filterSchema == null || filterSchema.isEmpty()) {
            return List.of();
        }

        Map<String, Map<String, Object>> attrByKey = new HashMap<>();
        if (rt.getAttributeSchema() != null) {
            for (Map<String, Object> attr : rt.getAttributeSchema()) {
                String k = stringField(attr, "key");
                if (!k.isEmpty()) {
                    attrByKey.put(k, attr);
                }
            }
        }

        List<PublicDynamicFilterField> fields = new ArrayList<>();
        for (Map<String, Object> entry : filterSchema) {
            String key = stringField(entry, "key");
            if (key.isEmpty()) {
                continue;
            }
            Map<String, Object> attrMeta = attrByKey.get(key);
            String label = stringField(entry, "label");
            if (label.isEmpty() && attrMeta != null) {
                label = stringField(attrMeta, "label");
            }
            if (label.isEmpty()) {
                label = key;
            }

            String type = stringField(entry, "type");
            if (type.isEmpty()) {
                type = "select";
            }

            String source = stringField(entry, "source");
            if (source.isEmpty()) {
                source = "capacity".equalsIgnoreCase(key) ? "column" : "attributes";
            }

            List<String> options = List.of();
            if ("select".equalsIgnoreCase(type)) {
                Map<String, String> mergedOptions = new LinkedHashMap<>();
                addNormalizedOptions(mergedOptions, extractStringList(entry.get("options")));
                if (attrMeta != null) {
                    addNormalizedOptions(mergedOptions, extractStringList(attrMeta.get("options")));
                }
                for (Resource res : typeResources) {
                    if (res.getAttributes() == null) {
                        continue;
                    }
                    Object liveVal = res.getAttributes().get(key);
                    if (liveVal instanceof String str && !str.isBlank()) {
                        addNormalizedOptions(mergedOptions, List.of(str));
                    }
                }
                options = new ArrayList<>(mergedOptions.values());
            }

            fields.add(new PublicDynamicFilterField(key, label, type, source, options));
        }

        return fields;
    }

    private boolean matchesLocation(Venue venue, String normalizedCity, String normalizedDistrict) {
        if (!normalizedCity.isEmpty()
                && !VietnameseTextNormalizer.containsNormalized(venue.getCity(), normalizedCity)) {
            return false;
        }
        if (!normalizedDistrict.isEmpty()) {
            boolean matchesDist = VietnameseTextNormalizer.containsNormalized(venue.getDistrict(), normalizedDistrict)
                    || VietnameseTextNormalizer.containsNormalized(venue.getWard(), normalizedDistrict)
                    || VietnameseTextNormalizer.containsNormalized(venue.getAddress(), normalizedDistrict);
            if (!matchesDist) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesResourceFilters(Resource resource, ResourceType type, ValidatedQuery query) {
        if (type == null) {
            return false;
        }
        if (query.category() != null && type.getCategory() != query.category()) {
            return false;
        }
        if (query.resourceTypeId() != null && !type.getId().equals(query.resourceTypeId())) {
            return false;
        }
        if (query.resourceTypeCode() != null && !query.resourceTypeCode().equalsIgnoreCase(type.getCode())) {
            return false;
        }
        if (query.minCapacity() != null) {
            if (resource.getCapacity() == null || resource.getCapacity() < query.minCapacity()) {
                return false;
            }
        }

        if (!query.dynamicFilters().isEmpty()) {
            Map<String, Object> attrs = resource.getAttributes() == null ? Map.of() : resource.getAttributes();
            Map<String, Map<String, Object>> filterMetaByKey = indexFilterSchema(type);

            for (Map.Entry<String, String> filter : query.dynamicFilters().entrySet()) {
                String key = filter.getKey();
                String expectedRaw = filter.getValue();
                Map<String, Object> meta = filterMetaByKey.get(key);
                String filterType = meta == null ? "" : stringField(meta, "type");
                String source = meta == null ? "attributes" : stringField(meta, "source");

                if ("column".equalsIgnoreCase(source) && "capacity".equalsIgnoreCase(key)) {
                    int minVal = parsePositiveInt(expectedRaw, "Giá trị bộ lọc không hợp lệ");
                    if (resource.getCapacity() == null || resource.getCapacity() < minVal) {
                        return false;
                    }
                    continue;
                }

                Object actualVal = attrs.get(key);
                if ("boolean".equalsIgnoreCase(filterType)
                        || "true".equalsIgnoreCase(expectedRaw)
                        || "false".equalsIgnoreCase(expectedRaw)) {
                    boolean expectedBool = Boolean.parseBoolean(expectedRaw);
                    if (!matchesBoolean(actualVal, expectedBool)) {
                        return false;
                    }
                } else if ("number_min".equalsIgnoreCase(filterType)) {
                    int minVal = parsePositiveInt(expectedRaw, "Giá trị bộ lọc không hợp lệ");
                    if (!matchesNumberMin(actualVal, minVal)) {
                        return false;
                    }
                } else {
                    if (!matchesSelectOrText(actualVal, expectedRaw)) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    private boolean matchesKeyword(
            Venue venue,
            List<Resource> matchedResources,
            Map<UUID, ResourceType> typesById,
            String normalizedQ
    ) {
        if (normalizedQ.isEmpty()) {
            return true;
        }
        if (VietnameseTextNormalizer.containsNormalized(venue.getName(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(venue.getDescription(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(venue.getAddress(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(venue.getWard(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(venue.getDistrict(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(venue.getCity(), normalizedQ)
                || VietnameseTextNormalizer.containsNormalized(venue.getSlug(), normalizedQ)) {
            return true;
        }

        for (Resource res : matchedResources) {
            if (VietnameseTextNormalizer.containsNormalized(res.getName(), normalizedQ)
                    || VietnameseTextNormalizer.containsNormalized(res.getDescription(), normalizedQ)) {
                return true;
            }
            ResourceType type = typesById.get(res.getResourceTypeId());
            if (type != null && (VietnameseTextNormalizer.containsNormalized(type.getName(), normalizedQ)
                    || VietnameseTextNormalizer.containsNormalized(type.getCode(), normalizedQ))) {
                return true;
            }
            if (res.getAttributes() != null) {
                for (Object val : res.getAttributes().values()) {
                    if (val instanceof String s && VietnameseTextNormalizer.containsNormalized(s, normalizedQ)) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private boolean matchesTimeWindow(AvailabilitySlotResponse slot, LocalTime startTime, LocalTime endTime) {
        if (startTime == null && endTime == null) {
            return true;
        }
        LocalTime sStart = slot.startTime();
        LocalTime sEnd = slot.endTime();
        if (startTime != null && endTime != null) {
            long windowMinutes = Duration.between(startTime, endTime).toMinutes();
            if (windowMinutes >= slot.durationMinutes()) {
                return !sStart.isBefore(startTime) && !sEnd.isAfter(endTime);
            }
            // Narrow time window shorter than slot duration: match overlapping slot
            return sStart.isBefore(endTime) && sEnd.isAfter(startTime);
        }
        if (startTime != null) {
            return !sStart.isBefore(startTime);
        }
        return !sEnd.isAfter(endTime);
    }

    private PriceRange computeVenuePriceRange(List<Resource> resources, List<PricingRule> venueRules, LocalDate date) {
        if (resources.isEmpty() || venueRules.isEmpty()) {
            return new PriceRange(null, null);
        }
        List<PricingRule> validRules = venueRules.stream()
                .filter(rule -> (rule.getValidFrom() == null || !rule.getValidFrom().isAfter(date))
                        && (rule.getValidTo() == null || !rule.getValidTo().isBefore(date)))
                .toList();

        Long min = null;
        Long max = null;
        for (Resource res : resources) {
            for (PricingRule rule : validRules) {
                if (!ruleAppliesToResource(rule, res)) {
                    continue;
                }
                long price = rule.getPricePerHour();
                min = min == null ? price : Math.min(min, price);
                max = max == null ? price : Math.max(max, price);
            }
        }
        return new PriceRange(min, max);
    }

    private boolean ruleAppliesToResource(PricingRule rule, Resource resource) {
        if (rule.getResourceId() != null) {
            return rule.getResourceId().equals(resource.getId());
        }
        if (rule.getResourceTypeId() != null) {
            return rule.getResourceTypeId().equals(resource.getResourceTypeId());
        }
        return true;
    }

    private VenueImageResponse pickCoverImage(List<VenueImageResponse> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        return images.stream()
                .filter(img -> img.resourceId() == null)
                .findFirst()
                .orElse(images.get(0));
    }

    private List<String> extractHighlightTags(List<Resource> resources, Map<UUID, ResourceType> typesById) {
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        Integer maxStudyCapacity = null;

        for (Resource res : resources) {
            ResourceType type = typesById.get(res.getResourceTypeId());
            if (type == null) {
                continue;
            }
            if (type.getCategory() == ResourceCategory.HOC_TAP && res.getCapacity() != null && res.getCapacity() > 0) {
                maxStudyCapacity = maxStudyCapacity == null
                        ? res.getCapacity()
                        : Math.max(maxStudyCapacity, res.getCapacity());
            }

            Map<String, Object> attrs = res.getAttributes();
            if (attrs == null || attrs.isEmpty() || type.getAttributeSchema() == null) {
                continue;
            }
            for (Map<String, Object> attrDef : type.getAttributeSchema()) {
                if (tags.size() >= MAX_HIGHLIGHT_TAGS) {
                    break;
                }
                String key = stringField(attrDef, "key");
                String label = stringField(attrDef, "label");
                String attrType = stringField(attrDef, "type");
                Object val = attrs.get(key);
                if (val == null) {
                    continue;
                }
                if ("boolean".equalsIgnoreCase(attrType)) {
                    if (matchesBoolean(val, true) && !label.isEmpty()) {
                        tags.add(label);
                    }
                } else if (val instanceof String str && !str.isBlank()) {
                    tags.add(str.trim());
                }
            }
        }

        if (maxStudyCapacity != null && tags.size() < MAX_HIGHLIGHT_TAGS) {
            tags.add("Tối đa " + maxStudyCapacity + " người");
        }

        return tags.stream().limit(MAX_HIGHLIGHT_TAGS).toList();
    }

    private Comparator<ScoredVenueCard> buildComparator(String sort) {
        return switch (sort) {
            case "price_asc" -> Comparator
                    .comparing((ScoredVenueCard s) -> s.card().minPricePerHour(), Comparator.nullsLast(Long::compareTo))
                    .thenComparing(Comparator.comparingInt((ScoredVenueCard s) -> s.card().availableSlotCount()).reversed())
                    .thenComparing(s -> VietnameseTextNormalizer.normalize(s.card().name()));
            case "price_desc" -> Comparator
                    .comparing((ScoredVenueCard s) -> s.card().minPricePerHour(), Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(Comparator.comparingInt((ScoredVenueCard s) -> s.card().availableSlotCount()).reversed())
                    .thenComparing(s -> VietnameseTextNormalizer.normalize(s.card().name()));
            case "availability" -> Comparator
                    .comparingInt((ScoredVenueCard s) -> s.card().availableSlotCount()).reversed()
                    .thenComparing((ScoredVenueCard s) -> s.card().minPricePerHour(), Comparator.nullsLast(Long::compareTo))
                    .thenComparing(s -> VietnameseTextNormalizer.normalize(s.card().name()));
            case "name" -> Comparator
                    .comparing(s -> VietnameseTextNormalizer.normalize(s.card().name()));
            default -> Comparator
                    .comparing((ScoredVenueCard s) -> s.card().availableSlotCount() > 0 ? 0 : 1)
                    .thenComparing(s -> s.card().activeResourceCount() > 0 ? 0 : 1)
                    .thenComparing(s -> s.card().coverImageUrl() != null ? 0 : 1)
                    .thenComparing(ScoredVenueCard::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(s -> VietnameseTextNormalizer.normalize(s.card().name()));
        };
    }

    private static Map<String, Map<String, Object>> indexFilterSchema(ResourceType type) {
        if (type.getFilterSchema() == null || type.getFilterSchema().isEmpty()) {
            return Map.of();
        }
        Map<String, Map<String, Object>> result = new HashMap<>();
        for (Map<String, Object> field : type.getFilterSchema()) {
            String key = stringField(field, "key");
            if (!key.isEmpty()) {
                result.put(key, field);
            }
        }
        return result;
    }

    private static boolean matchesBoolean(Object actual, boolean expected) {
        if (actual == null) {
            return false;
        }
        if (actual instanceof Boolean boolVal) {
            return boolVal == expected;
        }
        String text = String.valueOf(actual).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(text) || "1".equals(text) || "yes".equals(text)) {
            return expected;
        }
        if ("false".equals(text) || "0".equals(text) || "no".equals(text)) {
            return !expected;
        }
        return false;
    }

    private static boolean matchesNumberMin(Object actual, int minVal) {
        if (actual == null) {
            return false;
        }
        if (actual instanceof Number num) {
            return num.doubleValue() >= minVal;
        }
        try {
            return Double.parseDouble(String.valueOf(actual).trim()) >= minVal;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static boolean matchesSelectOrText(Object actual, String expectedRaw) {
        if (actual == null) {
            return false;
        }
        if (actual instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null && VietnameseTextNormalizer.equalsNormalized(String.valueOf(item), expectedRaw)) {
                    return true;
                }
            }
            return false;
        }
        return VietnameseTextNormalizer.equalsNormalized(String.valueOf(actual), expectedRaw);
    }

    private static int parsePositiveInt(String raw, String errorMessage) {
        try {
            int val = Integer.parseInt(raw.trim());
            if (val < 1) {
                throw new AppException(ErrorCode.VALIDATION_ERROR, errorMessage);
            }
            return val;
        } catch (NumberFormatException ex) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, errorMessage);
        }
    }

    private static String stringField(Map<String, Object> map, String key) {
        if (map == null) {
            return "";
        }
        Object val = map.get(key);
        return val == null ? "" : String.valueOf(val).trim();
    }

    private static List<String> extractStringList(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (Object item : collection) {
            if (item != null) {
                String text = String.valueOf(item).trim();
                if (!text.isEmpty()) {
                    list.add(text);
                }
            }
        }
        return list;
    }

    private static void addNormalizedOptions(Map<String, String> target, List<String> values) {
        for (String val : values) {
            String norm = VietnameseTextNormalizer.normalize(val);
            if (!norm.isEmpty()) {
                target.merge(norm, val.trim(), VietnameseTextNormalizer::preferDisplayLabel);
            }
        }
    }

    private static ZoneId resolveZone(Venue venue) {
        String tz = venue.getTimezone();
        if (tz == null || tz.isBlank()) {
            return DEFAULT_ZONE;
        }
        try {
            return ZoneId.of(tz);
        } catch (DateTimeException ex) {
            return DEFAULT_ZONE;
        }
    }

    private static PublicVenueSearchResponse emptyResponse(LocalDate date, int page, int size) {
        return new PublicVenueSearchResponse(date, List.of(), page, size, 0, 0);
    }

    private static final class CityAccumulator {
        String displayCity = "";
        int venueCount = 0;
        final Map<String, String> districts = new LinkedHashMap<>();
    }

    private record PriceRange(Long min, Long max) {
    }

    private record ScoredVenueCard(PublicVenueCardResponse card, Instant createdAt) {
    }

    private record ValidatedQuery(
            String normalizedQ,
            String normalizedCity,
            String normalizedDistrict,
            ResourceCategory category,
            String resourceTypeCode,
            UUID resourceTypeId,
            LocalDate date,
            LocalTime startTime,
            LocalTime endTime,
            boolean onlyAvailable,
            Integer minCapacity,
            Map<String, String> dynamicFilters,
            String sort,
            int page,
            int size
    ) {
        boolean hasResourceFilter() {
            return category != null
                    || resourceTypeCode != null
                    || resourceTypeId != null
                    || minCapacity != null
                    || !dynamicFilters.isEmpty();
        }
    }
}
