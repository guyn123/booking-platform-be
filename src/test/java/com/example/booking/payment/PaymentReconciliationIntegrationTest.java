package com.example.booking.payment;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.gateway.PayOsGatewayClient;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.payment.util.PayOsSignatureUtils;
import com.example.booking.payment.util.VnPayUrlBuilder;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.payment.payos.enabled=true",
        "app.payment.payos.client-id=payos-it-client",
        "app.payment.payos.api-key=payos-it-key",
        "app.payment.payos.checksum-key=payos-it-checksum-secret-987654321",
        "app.payment.vnpay.enabled=true",
        "app.payment.vnpay.tmn-code=TESTTMN01",
        "app.payment.vnpay.hash-secret=VNPAYITSECRETKEY1234567890"
})
class PaymentReconciliationIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String PAYOS_CHECKSUM = "payos-it-checksum-secret-987654321";
    private static final String VNPAY_SECRET = "VNPAYITSECRETKEY1234567890";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @MockitoBean
    private PayOsGatewayClient payOsGatewayClient;

    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private EmailOutboxRepository emailOutboxRepository;
    @Autowired
    private BookingEventRepository bookingEventRepository;
    @Autowired
    private BookingRepository bookingRepository;
    @Autowired
    private PricingRuleRepository pricingRuleRepository;
    @Autowired
    private BookingPolicyRepository bookingPolicyRepository;
    @Autowired
    private ResourceRepository resourceRepository;
    @Autowired
    private ResourceTypeRepository resourceTypeRepository;
    @Autowired
    private VenueOpeningHoursRepository venueOpeningHoursRepository;
    @Autowired
    private VenueRepository venueRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private EmailOtpRepository emailOtpRepository;
    @Autowired
    private AppUserRepository appUserRepository;
    @Autowired
    private TenantRepository tenantRepository;

    private ResourceType badmintonType;

    @BeforeEach
    void setUp() {
        cleanAll();
        badmintonType = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .active(true)
                .build());
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        paymentRepository.deleteAll();
        emailOutboxRepository.deleteAll();
        bookingEventRepository.deleteAll();
        bookingRepository.deleteAll();
        pricingRuleRepository.deleteAll();
        bookingPolicyRepository.deleteAll();
        resourceRepository.deleteAll();
        resourceTypeRepository.deleteAll();
        venueOpeningHoursRepository.deleteAll();
        venueRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();
    }

    @Test
    void payOsWebhookIdempotencyDepositGateClaimTicketCounterCollectAndRefund_endToEnd() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        VenueFixture fixture = setupVenueAndCourt("reconcile-owner@fitzone.vn", "fitzone-reconcile", targetDayOfWeek);
        String staffToken = createStaffAndLogin(fixture.tenantId(), "reconcile-staff@fitzone.vn");
        String otherOwnerToken = setupVenueAndCourt("other-rec@other.vn", "other-reconcile", targetDayOfWeek).ownerToken();
        String customerToken = registerAndLoginCustomer("cust-rec@example.com");

        // 1. Customer creates hold (16:00-18:00 -> total 200,000 VND, 30% deposit = 60,000 VND)
        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.depositRequired").value(60000))
                .andReturn();
        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String bookingId = holdData.path("id").asText();
        String bookingCode = holdData.path("code").asText();
        String holdToken = holdData.path("holdToken").asText();

        // 2. Direct /confirm WITHOUT paying deposit MUST be blocked with 400 DEPOSIT_PAYMENT_REQUIRED
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Nguyễn Thành",
                                  "guestPhone": "0912345678",
                                  "guestEmail": "thanh@example.com"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DEPOSIT_PAYMENT_REQUIRED"));

        // 3. Initialize payOS VIETQR deposit payment
        when(payOsGatewayClient.createPaymentLink(any())).thenAnswer(inv -> {
            PayOsGatewayClient.PayOsCreateLinkCommand cmd = inv.getArgument(0);
            return new PayOsGatewayClient.PayOsPaymentLinkResult(
                    cmd.orderCode(),
                    "pl_rec_001",
                    "https://pay.payos.vn/web/pl_rec_001",
                    "000201010212PAYOSREC63049999",
                    "970422",
                    "462005492005",
                    "LE ANH QUAN",
                    "PENDING"
            );
        });

        MvcResult payInitRes = mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR",
                                  "guestName": "Nguyễn Thành",
                                  "guestPhone": "0912345678",
                                  "guestEmail": "thanh@example.com"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.provider").value("PAYOS"))
                .andReturn();
        long orderCode = Long.parseLong(objectMapper.readTree(payInitRes.getResponse().getContentAsString())
                .path("data").path("providerTxnRef").asString());

        // 4. payOS dashboard verification ping (orderCode=123) succeeds with valid signature
        Map<String, Object> pingData = new LinkedHashMap<>();
        pingData.put("orderCode", 123);
        pingData.put("amount", 3000);
        pingData.put("description", "VQRIO123");
        pingData.put("code", "00");
        String pingSig = PayOsSignatureUtils.signSortedData(pingData, PAYOS_CHECKSUM);
        mockMvc.perform(post("/api/v1/public/payments/payos/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "00", "desc", "success", "success", true,
                                "data", pingData, "signature", pingSig
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.testPing").value(true));

        // 5. Forged payOS webhook signature rejected with 401 INVALID_WEBHOOK_SIGNATURE
        Map<String, Object> webhookData = new LinkedHashMap<>();
        webhookData.put("orderCode", orderCode);
        webhookData.put("amount", 60000);
        webhookData.put("description", "DATCHO " + bookingCode);
        webhookData.put("accountNumber", "462005492005");
        webhookData.put("reference", "FT263649999");
        webhookData.put("transactionDateTime", "2026-12-30 17:05:00");
        webhookData.put("currency", "VND");
        webhookData.put("paymentLinkId", "pl_rec_001");
        webhookData.put("code", "00");
        webhookData.put("desc", "Thành công");

        mockMvc.perform(post("/api/v1/public/payments/payos/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "00", "desc", "success", "success", true,
                                "data", webhookData, "signature", "bad_signature"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_SIGNATURE"));

        // 6. Valid payOS webhook reconciles payment, auto-confirms booking, and syncs v_booking_payment
        String validSig = PayOsSignatureUtils.signSortedData(webhookData, PAYOS_CHECKSUM);
        String validWebhookBody = objectMapper.writeValueAsString(Map.of(
                "code", "00", "desc", "success", "success", true,
                "data", webhookData, "signature", validSig
        ));

        mockMvc.perform(post("/api/v1/public/payments/payos/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validWebhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.processed").value(true))
                .andExpect(jsonPath("$.data.alreadyProcessed").value(false))
                .andExpect(jsonPath("$.data.bookingStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.netPaid").value(60000))
                .andExpect(jsonPath("$.data.paymentStatus").value("DEPOSIT_PAID"));

        // 7. Replaying exact same payOS webhook twice MUST be 100% idempotent (zero duplicate rows/events)
        int eventCountAfterFirstWebhook = bookingEventRepository
                .findAllByBookingIdOrderByCreatedAtAscIdAsc(UUID.fromString(bookingId)).size();

        for (int replay = 0; replay < 2; replay++) {
            mockMvc.perform(post("/api/v1/public/payments/payos/webhook")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validWebhookBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.processed").value(true))
                    .andExpect(jsonPath("$.data.alreadyProcessed").value(true))
                    .andExpect(jsonPath("$.data.netPaid").value(60000))
                    .andExpect(jsonPath("$.data.paymentStatus").value("DEPOSIT_PAID"));
        }

        assertThat(paymentRepository.findAllByBookingIdOrderByCreatedAtDesc(UUID.fromString(bookingId))).hasSize(1);
        assertThat(bookingEventRepository.findAllByBookingIdOrderByCreatedAtAscIdAsc(UUID.fromString(bookingId)))
                .hasSize(eventCountAfterFirstWebhook);

        // 8. Customer polls payment-status -> sees CONFIRMED + DEPOSIT_PAID, then claims ticket once
        mockMvc.perform(get("/api/v1/public/bookings/" + bookingId + "/payment-status")
                        .param("holdToken", holdToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bookingStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.netPaid").value(60000))
                .andExpect(jsonPath("$.data.remainingAmount").value(140000))
                .andExpect(jsonPath("$.data.paymentStatus").value("DEPOSIT_PAID"));

        MvcResult claimRes = mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/claim-ticket")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"holdToken": "%s"}
                                """.formatted(holdToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manageToken").isNotEmpty())
                .andExpect(jsonPath("$.data.booking.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.booking.netPaid").value(60000))
                .andExpect(jsonPath("$.data.booking.paymentStatus").value("DEPOSIT_PAID"))
                .andReturn();
        String manageToken = objectMapper.readTree(claimRes.getResponse().getContentAsString())
                .path("data").path("manageToken").asString();

        // Second claim attempt fails because holdTokenHash was wiped on first claim
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/claim-ticket")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"holdToken": "%s"}
                                """.formatted(holdToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_TOKEN"));

        // Self-service manage link reflects v_booking_payment status
        mockMvc.perform(get("/api/v1/public/bookings/manage/" + manageToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.netPaid").value(60000))
                .andExpect(jsonPath("$.data.paymentStatus").value("DEPOSIT_PAID"));

        // 9. Daily operations schedule shows synced netPaid & paymentStatus from v_booking_payment
        mockMvc.perform(get("/api/v1/manage/venues/" + fixture.venueId() + "/schedule")
                        .header("Authorization", "Bearer " + staffToken)
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].bookings[0].code").value(bookingCode))
                .andExpect(jsonPath("$.data.resources[0].bookings[0].netPaid").value(60000))
                .andExpect(jsonPath("$.data.resources[0].bookings[0].paymentStatus").value("DEPOSIT_PAID"));

        // 10. Staff collects remaining 140,000 VND CASH at counter -> PAID (idempotent with providerTxnRef)
        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments/collect")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "CASH",
                                  "kind": "BALANCE",
                                  "providerTxnRef": "CASH-REC-001",
                                  "note": "Thu nốt phần còn lại tại sân"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.alreadyProcessed").value(false))
                .andExpect(jsonPath("$.data.payment.amount").value(140000))
                .andExpect(jsonPath("$.data.overview.netPaid").value(200000))
                .andExpect(jsonPath("$.data.overview.remainingAmount").value(0))
                .andExpect(jsonPath("$.data.overview.paymentStatus").value("PAID"));

        // Replaying exact same counter collect with same providerTxnRef is idempotent
        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments/collect")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "CASH",
                                  "kind": "BALANCE",
                                  "providerTxnRef": "CASH-REC-001"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alreadyProcessed").value(true))
                .andExpect(jsonPath("$.data.overview.netPaid").value(200000));

        // Attempting to collect again when already PAID fails with 400 INVALID_PAYMENT_AMOUNT
        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments/collect")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "CASH",
                                  "kind": "BALANCE",
                                  "amount": 10000
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_AMOUNT"));

        // 11. Partial refund 50,000 -> netPaid=150,000; over-refund rejected; full remaining refund -> REFUNDED
        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments/refund")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "VIETQR",
                                  "amount": 50000,
                                  "reason": "Trời mưa hoàn một phần",
                                  "providerTxnRef": "REFUND-001"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.overview.netPaid").value(150000))
                .andExpect(jsonPath("$.data.overview.paymentStatus").value("DEPOSIT_PAID"));

        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments/refund")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "VIETQR",
                                  "amount": 160000,
                                  "reason": "Vượt số tiền đã thu"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_AMOUNT"));

        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments/refund")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "CASH",
                                  "amount": 150000,
                                  "reason": "Hoàn nốt toàn bộ"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.overview.netPaid").value(0))
                .andExpect(jsonPath("$.data.overview.paymentStatus").value("REFUNDED"));

        // 12. Security checks: CUSTOMER -> 403, other tenant OWNER -> 404
        mockMvc.perform(get("/api/v1/manage/bookings/" + bookingId + "/payments/summary")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/manage/bookings/" + bookingId + "/payments/summary")
                        .header("Authorization", "Bearer " + otherOwnerToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
    }

    @Test
    void staffManualConfirmCancelAndVnPayIpnIdempotency_endToEnd() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(3);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        VenueFixture fixture = setupVenueAndCourt("vnp-owner@fitzone.vn", "fitzone-vnp-ipn", targetDayOfWeek);

        // Hold slot 17:00-18:00 (120,000 VND, 30% deposit = 36,000 VND)
        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String bookingId = holdData.path("id").asText();
        String holdToken = holdData.path("holdToken").asText();

        // 1. Initialize VNPAY deposit payment
        MvcResult vnpInitRes = mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VNPAY",
                                  "guestName": "Trần Lan",
                                  "guestPhone": "0909111222"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.amount").value(36000))
                .andReturn();
        String txnRef = objectMapper.readTree(vnpInitRes.getResponse().getContentAsString())
                .path("data").path("providerTxnRef").asString();

        // 2. Invalid VNPay IPN signature -> RspCode = 97
        mockMvc.perform(get("/api/v1/public/payments/vnpay/ipn")
                        .param("vnp_TmnCode", "TESTTMN01")
                        .param("vnp_Amount", "3600000")
                        .param("vnp_TxnRef", txnRef)
                        .param("vnp_ResponseCode", "00")
                        .param("vnp_TransactionStatus", "00")
                        .param("vnp_SecureHash", "invalidhash"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.RspCode").value("97"));

        // 3. Valid VNPay IPN -> RspCode = 00 & auto-confirms booking
        String hashInput = "vnp_Amount=3600000&vnp_ResponseCode=00&vnp_TmnCode=TESTTMN01"
                + "&vnp_TransactionNo=14567890&vnp_TransactionStatus=00&vnp_TxnRef=" + txnRef;
        String validHash = VnPayUrlBuilder.hmacSha512Hex(hashInput, VNPAY_SECRET);

        mockMvc.perform(get("/api/v1/public/payments/vnpay/ipn")
                        .param("vnp_TmnCode", "TESTTMN01")
                        .param("vnp_Amount", "3600000")
                        .param("vnp_TxnRef", txnRef)
                        .param("vnp_TransactionNo", "14567890")
                        .param("vnp_ResponseCode", "00")
                        .param("vnp_TransactionStatus", "00")
                        .param("vnp_SecureHash", validHash))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.RspCode").value("00"));

        // 4. Duplicate VNPay IPN -> RspCode = 02 (Order already confirmed, idempotent)
        mockMvc.perform(get("/api/v1/public/payments/vnpay/ipn")
                        .param("vnp_TmnCode", "TESTTMN01")
                        .param("vnp_Amount", "3600000")
                        .param("vnp_TxnRef", txnRef)
                        .param("vnp_TransactionNo", "14567890")
                        .param("vnp_ResponseCode", "00")
                        .param("vnp_TransactionStatus", "00")
                        .param("vnp_SecureHash", validHash))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.RspCode").value("02"));

        // 5. Staff initializes a pending CASH balance payment, cancels it, initializes again, and confirms manually
        MvcResult pendingBalanceRes = mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"method": "CASH", "kind": "BALANCE"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.amount").value(84000))
                .andReturn();
        String pendingId1 = objectMapper.readTree(pendingBalanceRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        mockMvc.perform(post("/api/v1/manage/payments/" + pendingId1 + "/cancel")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Khách đổi phương thức\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payment.status").value("CANCELLED"));

        MvcResult pendingBalanceRes2 = mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"method": "CASH", "kind": "BALANCE"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String pendingId2 = objectMapper.readTree(pendingBalanceRes2.getResponse().getContentAsString())
                .path("data").path("id").asString();

        mockMvc.perform(post("/api/v1/manage/payments/" + pendingId2 + "/confirm")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Đã nhận tiền mặt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alreadyProcessed").value(false))
                .andExpect(jsonPath("$.data.overview.netPaid").value(120000))
                .andExpect(jsonPath("$.data.overview.paymentStatus").value("PAID"));

        // Confirm replay is idempotent
        mockMvc.perform(post("/api/v1/manage/payments/" + pendingId2 + "/confirm")
                        .header("Authorization", "Bearer " + fixture.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alreadyProcessed").value(true))
                .andExpect(jsonPath("$.data.overview.netPaid").value(120000));

        List<BookingEvent> events = bookingEventRepository
                .findAllByBookingIdOrderByCreatedAtAscIdAsc(UUID.fromString(bookingId));
        assertThat(events).extracting(BookingEvent::getEventType)
                .contains("PAYMENT_WEBHOOK_RECONCILED", "BOOKING_CONFIRMED", "PAYMENT_CANCELLED", "PAYMENT_CONFIRMED");
    }

    private record VenueFixture(UUID tenantId, String ownerToken, String venueId, String courtId) {
    }

    private VenueFixture setupVenueAndCourt(String email, String slug, short openDayOfWeek) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner Rec"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode loginData = objectMapper.readTree(loginRes.getResponse().getContentAsString()).path("data");

        MvcResult tenantRes = mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + loginData.path("accessToken").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"FitZone Rec Tenant " + slug + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID tenantId = UUID.fromString(objectMapper.readTree(tenantRes.getResponse().getContentAsString())
                .path("data").path("id").asString());

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + loginData.path("refreshToken").asString() + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String ownerToken = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();

        MvcResult venueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "FitZone Rec",
                                  "address": "123 Nguyễn Trãi",
                                  "city": "Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "15:00", "closeTime": "21:00"}
                                  ]
                                }
                                """.formatted(slug, openDayOfWeek)))
                .andExpect(status().isCreated())
                .andReturn();
        String venueId = objectMapper.readTree(venueRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        MvcResult courtRes = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"resourceTypeId": "%s", "name": "Sân 01", "capacity": 4}
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        String courtId = objectMapper.readTree(courtRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/policies/" + badmintonType.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requireLogin": false,
                                  "holdMinutes": 10,
                                  "minAdvanceMinutes": 0,
                                  "maxAdvanceDays": 30,
                                  "freeCancelHours": 2,
                                  "depositPercent": 30
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giờ thường",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "15:00",
                                  "endTime": "17:00",
                                  "pricePerHour": 80000
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giờ vàng",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "17:00",
                                  "endTime": "21:00",
                                  "pricePerHour": 120000
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        return new VenueFixture(tenantId, ownerToken, venueId, courtId);
    }

    private String createStaffAndLogin(UUID tenantId, String email) throws Exception {
        appUserRepository.save(AppUser.builder()
                .tenantId(tenantId)
                .email(email)
                .passwordHash(passwordEncoder.encode("Password123"))
                .fullName("Lễ Tân Đối Soát")
                .role(UserRole.STAFF)
                .status(UserStatus.ACTIVE)
                .build());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }

    private String registerAndLoginCustomer(String email) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Customer Rec"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }
}
