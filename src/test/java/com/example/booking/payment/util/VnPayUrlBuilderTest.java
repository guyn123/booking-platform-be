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
    }
}
