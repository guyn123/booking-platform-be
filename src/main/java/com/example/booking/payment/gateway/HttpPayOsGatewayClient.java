package com.example.booking.payment.gateway;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.payment.config.PayOsProperties;
import com.example.booking.payment.util.PayOsSignatureUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Client gọi trực tiếp API {@code POST /v2/payment-requests} của payOS bằng JDK {@link HttpClient}.
 * Tuyệt đối không log thông tin khóa bí mật ({@code apiKey}, {@code checksumKey}).
 */
@Slf4j
@Component
public class HttpPayOsGatewayClient implements PayOsGatewayClient {

    private final PayOsProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpPayOsGatewayClient(PayOsProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        int connectMs = properties.connectTimeoutMs() > 0 ? properties.connectTimeoutMs() : 15000;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectMs))
                .build();
    }

    @Override
    public PayOsPaymentLinkResult createPaymentLink(PayOsCreateLinkCommand command) {
        if (!properties.isConfigured()) {
            throw new AppException(ErrorCode.PAYMENT_METHOD_NOT_CONFIGURED, "Cổng thanh toán payOS chưa được cấu hình");
        }

        String signature = PayOsSignatureUtils.signCreatePaymentRequest(
                command.amount(),
                command.cancelUrl(),
                command.description(),
                command.orderCode(),
                command.returnUrl(),
                properties.checksumKey().trim()
        );

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderCode", command.orderCode());
        body.put("amount", command.amount());
        body.put("description", command.description());
        if (command.buyerName() != null && !command.buyerName().isBlank()) {
            body.put("buyerName", command.buyerName());
        }
        if (command.buyerEmail() != null && !command.buyerEmail().isBlank()) {
            body.put("buyerEmail", command.buyerEmail());
        }
        if (command.buyerPhone() != null && !command.buyerPhone().isBlank()) {
            body.put("buyerPhone", command.buyerPhone());
        }
        body.put("items", List.of(Map.of(
                "name", command.itemName() == null ? "Dat cho" : command.itemName(),
                "quantity", 1,
                "price", command.amount()
        )));
        body.put("cancelUrl", command.cancelUrl());
        body.put("returnUrl", command.returnUrl());
        if (command.expiresAt() != null) {
            body.put("expiredAt", command.expiresAt().getEpochSecond());
        }
        body.put("signature", signature);

        String endpoint = stripTrailingSlash(properties.baseUrl().trim()) + "/v2/payment-requests";
        int readMs = properties.readTimeoutMs() > 0 ? properties.readTimeoutMs() : 20000;

        try {
            String jsonBody = objectMapper.writeValueAsString(body);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofMillis(readMs))
                    .header("Content-Type", "application/json")
                    .header("x-client-id", properties.clientId().trim())
                    .header("x-api-key", properties.apiKey().trim())
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("payOS createPaymentLink failed with HTTP {} for orderCode={}",
                        response.statusCode(), command.orderCode());
                throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
            }

            JsonNode root = objectMapper.readTree(response.body());
            String code = root.path("code").asString("");
            if (!"00".equals(code)) {
                log.warn("payOS createPaymentLink rejected orderCode={} with code={} desc={}",
                        command.orderCode(), code, root.path("desc").asString(""));
                throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
            }

            JsonNode data = root.path("data");
            String qrCode = data.path("qrCode").asString("");
            String checkoutUrl = data.path("checkoutUrl").asString("");
            String paymentLinkId = data.path("paymentLinkId").asString("");
            if (qrCode.isBlank() || checkoutUrl.isBlank()) {
                log.warn("payOS createPaymentLink returned incomplete data for orderCode={}", command.orderCode());
                throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
            }

            return new PayOsPaymentLinkResult(
                    data.path("orderCode").asLong(command.orderCode()),
                    paymentLinkId,
                    checkoutUrl,
                    qrCode,
                    textOrNull(data.path("bin")),
                    textOrNull(data.path("accountNumber")),
                    textOrNull(data.path("accountName")),
                    data.path("status").asString("PENDING")
            );
        } catch (AppException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("payOS createPaymentLink interrupted for orderCode={}", command.orderCode());
            throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        } catch (IOException | JacksonException ex) {
            log.warn("payOS createPaymentLink error for orderCode={}: {}", command.orderCode(), ex.getMessage());
            throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        }
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String text = node.asString("");
        return text.isBlank() ? null : text;
    }
}
