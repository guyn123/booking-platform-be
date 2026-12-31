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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VenueServiceTest {

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private VenueOpeningHoursRepository openingHoursRepository;

    @Mock
    private AuditLogService auditLogService;

    private VenueService venueService;

    @BeforeEach
    void setUp() {
        venueService = new VenueService(venueRepository, openingHoursRepository, auditLogService);
    }

    @Test
    void createVenue_validRequestWithOpeningHours_savesScopedToTenant() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        CreateVenueRequest req = new CreateVenueRequest(
                "fitzone-nguyen-trai",
                "Sân cầu lông FitZone",
                "8 sân thảm tiêu chuẩn",
                "123 Nguyễn Trãi",
                "Thượng Đình",
                "Thanh Xuân",
                "Hà Nội",
                new BigDecimal("21.001234"),
                new BigDecimal("105.812345"),
                "0901234567",
                "contact@fitzone.vn",
                null,
                List.of(
                        new OpeningHoursItemRequest((short) 1, LocalTime.of(6, 0), LocalTime.of(22, 0)),
                        new OpeningHoursItemRequest((short) 7, LocalTime.of(7, 0), LocalTime.of(21, 0))
                )
        );

        when(venueRepository.existsBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(false);
        when(venueRepository.save(any(Venue.class))).thenAnswer(inv -> {
            Venue v = inv.getArgument(0);
            v.setId(venueId);
            return v;
        });
        when(openingHoursRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        VenueResponse res = venueService.createVenue(tenantId, req);

        assertThat(res.id()).isEqualTo(venueId);
        assertThat(res.tenantId()).isEqualTo(tenantId);
        assertThat(res.slug()).isEqualTo("fitzone-nguyen-trai");
        assertThat(res.timezone()).isEqualTo(Venue.DEFAULT_TIMEZONE);
        assertThat(res.openingHours()).hasSize(2);
    }

    @Test
    void createVenue_duplicateSlug_throwsConflict() {
        UUID tenantId = UUID.randomUUID();
        CreateVenueRequest req = new CreateVenueRequest(
                "fitzone-nguyen-trai", "FitZone", null, "123 NT", null, null, "Hà Nội",
                null, null, null, null, null, null
        );
        when(venueRepository.existsBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(true);

        assertThatThrownBy(() -> venueService.createVenue(tenantId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_SLUG_ALREADY_EXISTS);
    }

    @Test
    void createVenue_partialCoordinates_throwsInvalidCoordinates() {
        UUID tenantId = UUID.randomUUID();
        CreateVenueRequest req = new CreateVenueRequest(
                "fitzone-geo", "FitZone", null, "123 NT", null, null, "Hà Nội",
                new BigDecimal("21.000000"), null, null, null, null, null
        );

        assertThatThrownBy(() -> venueService.createVenue(tenantId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_COORDINATES);
    }

    @Test
    void getMyVenue_otherTenantVenue_throwsVenueNotFound() {
        UUID otherTenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        when(venueRepository.findByIdAndTenantId(venueId, otherTenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> venueService.getMyVenue(otherTenantId, venueId))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_NOT_FOUND);
    }

    @Test
    void updateVenue_staleVersion_throwsConcurrentModification() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("fitzone-1")
                .name("FitZone 1")
                .address("123 NT")
                .city("Hà Nội")
                .version(3L)
                .status(VenueStatus.ACTIVE)
                .build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));

        UpdateVenueRequest req = new UpdateVenueRequest(
                "fitzone-1", "FitZone 1 Updated", null, "123 NT", null, null, "Hà Nội",
                null, null, null, null, null, VenueStatus.ACTIVE, 1L
        );

        assertThatThrownBy(() -> venueService.updateVenue(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONCURRENT_MODIFICATION);
    }

    @Test
    void replaceOpeningHours_openTimeAfterOrEqualCloseTime_throwsInvalidOpeningHours() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone-1").build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));

        UpdateOpeningHoursRequest req = new UpdateOpeningHoursRequest(List.of(
                new OpeningHoursItemRequest((short) 1, LocalTime.of(22, 0), LocalTime.of(6, 0))
        ));

        assertThatThrownBy(() -> venueService.replaceOpeningHours(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_OPENING_HOURS);
    }

    @Test
    void replaceOpeningHours_duplicateDayOfWeek_throwsInvalidOpeningHours() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone-1").build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));

        UpdateOpeningHoursRequest req = new UpdateOpeningHoursRequest(List.of(
                new OpeningHoursItemRequest((short) 2, LocalTime.of(6, 0), LocalTime.of(12, 0)),
                new OpeningHoursItemRequest((short) 2, LocalTime.of(13, 0), LocalTime.of(22, 0))
        ));

        assertThatThrownBy(() -> venueService.replaceOpeningHours(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_OPENING_HOURS);
    }

    @Test
    void replaceOpeningHours_validSchedule_replacesAndReturnsSortedHours() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone-1").build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));
        when(openingHoursRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        UpdateOpeningHoursRequest req = new UpdateOpeningHoursRequest(List.of(
                new OpeningHoursItemRequest((short) 3, LocalTime.of(6, 0), LocalTime.of(22, 0)),
                new OpeningHoursItemRequest((short) 1, LocalTime.of(6, 0), LocalTime.of(22, 0))
        ));

        List<OpeningHoursResponse> result = venueService.replaceOpeningHours(tenantId, venueId, req);

        verify(openingHoursRepository).deleteAllByVenueIdAndTenantId(venueId, tenantId);
        verify(openingHoursRepository).flush();
        assertThat(result).extracting(OpeningHoursResponse::dayOfWeek).containsExactly((short) 1, (short) 3);
    }

    @Test
    void listMyVenues_loadsOpeningHoursInSingleBatchQuery() {
        UUID tenantId = UUID.randomUUID();
        UUID venue1Id = UUID.randomUUID();
        UUID venue2Id = UUID.randomUUID();
        Venue v1 = Venue.builder().id(venue1Id).tenantId(tenantId).slug("san-1").name("Sân 1").address("A").city("HN").build();
        Venue v2 = Venue.builder().id(venue2Id).tenantId(tenantId).slug("san-2").name("Sân 2").address("B").city("HN").build();
        VenueOpeningHours h1 = VenueOpeningHours.builder()
                .tenantId(tenantId).venueId(venue1Id).dayOfWeek((short) 1)
                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build();

        when(venueRepository.findAllByTenantIdOrderByCreatedAtAsc(tenantId)).thenReturn(List.of(v1, v2));
        when(openingHoursRepository.findAllByTenantIdOrderByVenueIdAscDayOfWeekAsc(tenantId)).thenReturn(List.of(h1));

        List<VenueResponse> venues = venueService.listMyVenues(tenantId);

        assertThat(venues).hasSize(2);
        assertThat(venues.get(0).openingHours()).hasSize(1);
        assertThat(venues.get(1).openingHours()).isEmpty();
        verify(openingHoursRepository).findAllByTenantIdOrderByVenueIdAscDayOfWeekAsc(tenantId);
    }

    @Test
    void updateBankAccount_validVietnamBank_normalizesAndSaves() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("fitzone-bank")
                .name("FitZone")
                .address("123 NT")
                .city("Hà Nội")
                .version(2L)
                .status(VenueStatus.ACTIVE)
                .build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));
        when(venueRepository.saveAndFlush(any(Venue.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateVenueBankAccountRequest req = new UpdateVenueBankAccountRequest(
                "970422",
                "4620 0549 2005",
                "  le anh quan ",
                2L
        );

        VenueBankAccountResponse res = venueService.updateBankAccount(tenantId, venueId, req);

        assertThat(res.venueId()).isEqualTo(venueId);
        assertThat(res.bankBin()).isEqualTo("970422");
        assertThat(res.bankShortName()).isEqualTo("MB");
        assertThat(res.bankAccountNo()).isEqualTo("462005492005");
        assertThat(res.bankAccountName()).isEqualTo("LE ANH QUAN");
        assertThat(res.configured()).isTrue();
    }

    @Test
    void updateBankAccount_invalidBankBin_throwsInvalidBankAccount() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone-bank").version(0L).build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));

        UpdateVenueBankAccountRequest req = new UpdateVenueBankAccountRequest(
                "12345",
                "462005492005",
                "LE ANH QUAN",
                0L
        );

        assertThatThrownBy(() -> venueService.updateBankAccount(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BANK_ACCOUNT);
    }

    @Test
    void updateBankAccount_staleVersion_throwsConcurrentModification() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder().id(venueId).tenantId(tenantId).slug("fitzone-bank").version(4L).build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));

        UpdateVenueBankAccountRequest req = new UpdateVenueBankAccountRequest(
                "970422",
                "462005492005",
                "LE ANH QUAN",
                1L
        );

        assertThatThrownBy(() -> venueService.updateBankAccount(tenantId, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONCURRENT_MODIFICATION);
    }

    @Test
    void clearBankAccount_clearsBankFieldsIdempotently() {
        UUID tenantId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        Venue existing = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("fitzone-bank")
                .bankBin("970422")
                .bankAccountNo("462005492005")
                .bankAccountName("LE ANH QUAN")
                .build();
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(existing));
        when(venueRepository.saveAndFlush(any(Venue.class))).thenAnswer(inv -> inv.getArgument(0));

        VenueBankAccountResponse res = venueService.clearBankAccount(tenantId, venueId);

        assertThat(res.configured()).isFalse();
        assertThat(res.bankBin()).isNull();
        assertThat(res.bankAccountNo()).isNull();
        assertThat(res.bankAccountName()).isNull();
    }
}
