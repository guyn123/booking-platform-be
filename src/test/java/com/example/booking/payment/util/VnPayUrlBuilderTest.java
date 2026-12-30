package com.example.booking.payment.util;

import com.example.booking.payment.config.VnPayProperties;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class VnPayUrlBuilderTest {

    @Test
    void buildPaymentUrl_producesSignedVnpaySandboxUrlWithAmountMultipliedBy100() {
        VnPayProperties props = new VnPayProperties(
                true,
                "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "TESTTMN01",
                "SECRETKEY1234567890ABCDEF",
                "http://localhost:3000/thanh-toan/vnpay-return",
                "2.1.0"
        );

        VnPayUrlBuilder.VnPayCreateCommand cmd = new VnPayUrlBuilder.VnPayCreateCommand(
                "VNP-DC-AB12CD34-1234",
                60000L,
                "DATCHO DC-AB12CD34",
                Instant.parse("2026-12-30T10:00:00Z"),
                Instant.parse("2026-12-30T10:10:00Z"),
                "127.0.0.1"
        );

        String url = VnPayUrlBuilder.buildPaymentUrl(cmd, props);

        assertThat(url).startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?");
        assertThat(url).contains("vnp_Amount=6000000");
        assertThat(url).contains("vnp_TmnCode=TESTTMN01");
        assertThat(url).contains("vnp_TxnRef=VNP-DC-AB12CD34-1234");
        assertThat(url).contains("vnp_OrderInfo=DATCHO+DC-AB12CD34");
        assertThat(url).contains("vnp_CreateDate=20261230170000");
        assertThat(url).contains("vnp_ExpireDate=20261230171000");
        assertThat(url).contains("&vnp_SecureHash=");

        String hash = url.substring(url.indexOf("vnp_SecureHash=") + "vnp_SecureHash=".length());
        assertThat(hash).hasSize(128).matches("^[0-9a-f]{128}$");

        // Verify IPN signature checker accepts valid params and rejects tampered amount
        java.util.Map<String, String> ipnParams = new java.util.LinkedHashMap<>();
        ipnParams.put("vnp_TmnCode", "TESTTMN01");
        ipnParams.put("vnp_Amount", "6000000");
        ipnParams.put("vnp_TxnRef", "VNP-DC-AB12CD34-1234");
        ipnParams.put("vnp_ResponseCode", "00");
        ipnParams.put("vnp_TransactionStatus", "00");
        String ipnHash = VnPayUrlBuilder.hmacSha512Hex(
                "vnp_Amount=6000000&vnp_ResponseCode=00&vnp_TmnCode=TESTTMN01&vnp_TransactionStatus=00&vnp_TxnRef=VNP-DC-AB12CD34-1234",
                props.hashSecret()
        );
        ipnParams.put("vnp_SecureHash", ipnHash);

        assertThat(VnPayUrlBuilder.verifyIpnSignature(ipnParams, props.hashSecret())).isTrue();

        ipnParams.put("vnp_Amount", "100000");
        assertThat(VnPayUrlBuilder.verifyIpnSignature(ipnParams, props.hashSecret())).isFalse();
    }
}
