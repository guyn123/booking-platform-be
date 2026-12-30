package com.example.booking.payment.util;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PayOsSignatureUtilsTest {

    @Test
    void signCreatePaymentRequest_isDeterministicAndMatchesSortedDataMap() {
        String checksumKey = "test-payos-checksum-key-123456";
        String sig1 = PayOsSignatureUtils.signCreatePaymentRequest(
                60000L,
                "http://localhost:3000/thanh-toan/ket-qua?status=cancelled",
                "DATCHO DC-AB12CD34",
                173557000012345L,
                "http://localhost:3000/thanh-toan/ket-qua?status=success",
                checksumKey
        );

        Map<String, Object> unsorted = new LinkedHashMap<>();
        unsorted.put("returnUrl", "http://localhost:3000/thanh-toan/ket-qua?status=success");
        unsorted.put("orderCode", 173557000012345L);
        unsorted.put("description", "DATCHO DC-AB12CD34");
        unsorted.put("cancelUrl", "http://localhost:3000/thanh-toan/ket-qua?status=cancelled");
        unsorted.put("amount", 60000L);

        String sig2 = PayOsSignatureUtils.signSortedData(unsorted, checksumKey);

        assertThat(sig1).hasSize(64).matches("^[0-9a-f]{64}$");
        assertThat(sig1).isEqualTo(sig2);
        assertThat(PayOsSignatureUtils.verifySignature(sig1, sig2.toUpperCase())).isTrue();
        assertThat(PayOsSignatureUtils.verifySignature(sig1, "0".repeat(64))).isFalse();
    }

    @Test
    void signCreatePaymentRequest_differentAmountProducesDifferentSignature() {
        String key = "secret-key";
        String s1 = PayOsSignatureUtils.signCreatePaymentRequest(36000L, "http://c", "DC-1", 1001L, "http://r", key);
        String s2 = PayOsSignatureUtils.signCreatePaymentRequest(36001L, "http://c", "DC-1", 1001L, "http://r", key);

        assertThat(s1).isNotEqualTo(s2);
    }
}
