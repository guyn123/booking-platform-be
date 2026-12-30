package com.example.booking.payment.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VietQrPayloadBuilderTest {

    @Test
    void crc16CcittFalse_matchesStandardTestVector() {
        // Standard EMVCo / CCITT-FALSE check value for ASCII "123456789" is 0x29B1
        assertThat(VietQrPayloadBuilder.crc16CcittFalse("123456789")).isEqualTo("29B1");
    }

    @Test
    void buildTransferContent_includesBookingCodeWithin25CharsAscii() {
        String content = VietQrPayloadBuilder.buildTransferContent("dc-ab12cd34");

        assertThat(content).isEqualTo("DATCHO DC-AB12CD34");
        assertThat(content.length()).isLessThanOrEqualTo(25);
        assertThat(content).matches("^[A-Z0-9\\- ]+$");
    }

    @Test
    void buildDynamicQr_buildsValidNapas247EmvcoPayloadWithBookingCodeAndValidCrc() {
        String transferContent = VietQrPayloadBuilder.buildTransferContent("DC-88AA99BB");
        String qr = VietQrPayloadBuilder.buildDynamicQr("970422", "462005492005", 60000L, transferContent);

        assertThat(qr).startsWith("000201010212");
        assertThat(qr).contains("0010A000000727");
        assertThat(qr).contains("0006970422");
        assertThat(qr).contains("0112462005492005");
        assertThat(qr).contains("0208QRIBFTTA");
        assertThat(qr).contains("5303704");
        assertThat(qr).contains("540560000");
        assertThat(qr).contains("5802VN");
        assertThat(qr).contains("0818DATCHO DC-88AA99BB");

        // Verify trailing 6304 + CRC matches recomputed CRC-16/CCITT-FALSE
        String prefixWithCrcTag = qr.substring(0, qr.length() - 4);
        String actualCrc = qr.substring(qr.length() - 4);
        assertThat(prefixWithCrcTag).endsWith("6304");
        assertThat(actualCrc).isEqualTo(VietQrPayloadBuilder.crc16CcittFalse(prefixWithCrcTag));
    }

    @Test
    void buildDynamicQr_invalidAmountOrBin_throwsIllegalArgument() {
        assertThatThrownBy(() -> VietQrPayloadBuilder.buildDynamicQr("97042", "462005492005", 50000L, "DATCHO DC-1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VietQrPayloadBuilder.buildDynamicQr("970422", "462005492005", 0L, "DATCHO DC-1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void buildQuickLinkImageUrl_encodesAmountBookingCodeAndAccountName() {
        String url = VietQrPayloadBuilder.buildQuickLinkImageUrl(
                "970422",
                "462005492005",
                60000L,
                "DATCHO DC-88AA99BB",
                "LE ANH QUAN"
        );

        assertThat(url).startsWith("https://img.vietqr.io/image/970422-462005492005-compact2.png?");
        assertThat(url).contains("amount=60000");
        assertThat(url).contains("addInfo=DATCHO+DC-88AA99BB");
        assertThat(url).contains("accountName=LE+ANH+QUAN");
    }
}
