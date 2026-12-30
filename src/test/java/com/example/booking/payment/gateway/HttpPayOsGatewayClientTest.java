package com.example.booking.payment.gateway;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.payment.config.PayOsProperties;
import com.example.booking.payment.util.PayOsSignatureUtils;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpPayOsGatewayClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void createPaymentLink_sendsHeadersAndValidSignatureAndParsesResponse() {
        AtomicReference<String> receivedClientId = new AtomicReference<>();
        AtomicReference<String> receivedApiKey = new AtomicReference<>();
        AtomicReference<String> receivedBody = new AtomicReference<>();

        server.createContext("/v2/payment-requests", exchange -> {
            receivedClientId.set(exchange.getRequestHeaders().getFirst("x-client-id"));
            receivedApiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            byte[] resp = """
                    {
                      "code": "00",
                      "desc": "success",
                      "data": {
                        "bin": "970422",
                        "accountNumber": "462005492005",
                        "accountName": "LE ANH QUAN",
                        "amount": 60000,
                        "description": "DATCHO DC-TEST01",
                        "orderCode": 173557000012345,
                        "paymentLinkId": "pl_123",
                        "status": "PENDING",
                        "checkoutUrl": "https://pay.payos.vn/web/pl_123",
                        "qrCode": "000201010212PAYOS6304AAAA"
                      }
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        PayOsProperties props = new PayOsProperties(
                true, baseUrl, "my-client-id", "my-api-key", "my-checksum-key",
                "http://localhost:3000/return", "http://localhost:3000/cancel", 3000, 3000
        );
        HttpPayOsGatewayClient client = new HttpPayOsGatewayClient(props, objectMapper);

        PayOsGatewayClient.PayOsPaymentLinkResult result = client.createPaymentLink(
                new PayOsGatewayClient.PayOsCreateLinkCommand(
                        173557000012345L,
                        60_000L,
                        "DATCHO DC-TEST01",
                        "Nguyen An",
                        "an@example.com",
                        "0912345678",
                        "Dat cho San 01",
                        Instant.parse("2026-12-30T10:10:00Z"),
                        "http://localhost:3000/return?code=DC-TEST01",
                        "http://localhost:3000/cancel?code=DC-TEST01"
                )
        );

        assertThat(receivedClientId.get()).isEqualTo("my-client-id");
        assertThat(receivedApiKey.get()).isEqualTo("my-api-key");

        JsonNode sentJson = objectMapper.readTree(receivedBody.get());
        String expectedSig = PayOsSignatureUtils.signCreatePaymentRequest(
                60_000L,
                "http://localhost:3000/cancel?code=DC-TEST01",
                "DATCHO DC-TEST01",
                173557000012345L,
                "http://localhost:3000/return?code=DC-TEST01",
                "my-checksum-key"
        );
        assertThat(sentJson.path("signature").asString()).isEqualTo(expectedSig);

        assertThat(result.orderCode()).isEqualTo(173557000012345L);
        assertThat(result.paymentLinkId()).isEqualTo("pl_123");
        assertThat(result.qrCode()).isEqualTo("000201010212PAYOS6304AAAA");
        assertThat(result.checkoutUrl()).isEqualTo("https://pay.payos.vn/web/pl_123");
        assertThat(result.bin()).isEqualTo("970422");
    }

    @Test
    void createPaymentLink_whenPayOsReturnsNonZeroCodeOrInvalidJson_throwsPaymentProviderError() {
        server.createContext("/v2/payment-requests", exchange -> {
            byte[] resp = "<html>Bad Gateway</html>".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        PayOsProperties props = new PayOsProperties(
                true, baseUrl, "cid", "key", "chk",
                "http://localhost:3000/return", "http://localhost:3000/cancel", 3000, 3000
        );
        HttpPayOsGatewayClient client = new HttpPayOsGatewayClient(props, objectMapper);

        assertThatThrownBy(() -> client.createPaymentLink(
                new PayOsGatewayClient.PayOsCreateLinkCommand(
                        123456L, 50_000L, "DATCHO DC-1", null, null, null,
                        "Dat cho", null, "http://localhost:3000/return", "http://localhost:3000/cancel"
                )
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_PROVIDER_ERROR);
    }
}
