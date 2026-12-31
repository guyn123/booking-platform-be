package com.example.booking.notification.service;

import com.example.booking.notification.config.MailProperties;
import com.example.booking.notification.entity.EmailOutbox;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Kết xuất nội dung HTML và văn bản thuần (plain text) an toàn chống XSS cho toàn bộ mẫu email ĐặtChỗ.
 */
@Component
@RequiredArgsConstructor
public class EmailTemplateRenderer {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VN_DATE_TIME = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");
    private static final DateTimeFormatter VN_TIME_ONLY = DateTimeFormatter.ofPattern("HH:mm");

    public record RenderedEmail(
            String toEmail,
            String subject,
            String htmlBody,
            String textBody
    ) {
    }

    private final MailProperties mailProperties;

    public RenderedEmail render(EmailOutbox outbox) {
        String template = outbox.getTemplate() == null ? "" : outbox.getTemplate().trim().toUpperCase(Locale.ROOT);
        Map<String, Object> payload = outbox.getPayload() == null ? Map.of() : outbox.getPayload();

        return switch (template) {
            case "OTP_REGISTER" -> renderOtpEmail(
                    outbox,
                    payload,
                    "[ĐặtChỗ] Mã OTP xác thực tài khoản",
                    "Xác thực email đăng ký tài khoản",
                    "Cảm ơn bạn đã đăng ký tài khoản trên ĐặtChỗ. Nhập mã OTP bên dưới để kích hoạt tài khoản:"
            );
            case "OTP_PASSWORD_RESET" -> renderOtpEmail(
                    outbox,
                    payload,
                    "[ĐặtChỗ] Mã OTP đặt lại mật khẩu",
                    "Yêu cầu đặt lại mật khẩu",
                    "Chúng tôi nhận được yêu cầu đặt lại mật khẩu cho tài khoản của bạn. Sử dụng mã OTP bên dưới để tiếp tục:"
            );
            case "OTP_BOOKING_CONFIRM" -> renderOtpEmail(
                    outbox,
                    payload,
                    "[ĐặtChỗ] Mã OTP xác nhận đặt chỗ",
                    "Xác nhận thông tin đặt chỗ",
                    "Nhập mã OTP bên dưới để hoàn tất xác nhận khung giờ đặt sân/phòng của bạn:"
            );
            case "BOOKING_CONFIRMED" -> renderBookingConfirmed(outbox, payload);
            case "BOOKING_CANCELLED" -> renderBookingCancelled(outbox, payload);
            case "STAFF_INVITATION" -> renderStaffInvitation(outbox, payload);
            default -> renderGeneric(outbox, payload);
        };
    }

    private RenderedEmail renderOtpEmail(
            EmailOutbox outbox,
            Map<String, Object> payload,
            String defaultSubject,
            String heading,
            String intro
    ) {
        String subject = nonBlank(outbox.getSubject(), defaultSubject);
        String otp = str(payload.get("otp"));
        String expires = str(payload.get("expiresMinutes"));
        if (expires.isEmpty()) expires = "10";

        String bodyHtml = """
                <h2 style="margin:0 0 12px;font-size:20px;color:#0F172A;">%s</h2>
                <p style="margin:0 0 20px;font-size:14px;line-height:1.6;color:#334155;">%s</p>
                <div style="margin:20px 0;padding:18px 24px;background:#EAF6FC;border:1px solid #BAE6FD;border-radius:12px;text-align:center;">
                  <div style="font-size:11px;font-weight:700;letter-spacing:1.2px;text-transform:uppercase;color:#1E7EB0;margin-bottom:6px;">MÃ XÁC THỰC OTP</div>
                  <div style="font-size:32px;font-weight:800;letter-spacing:8px;color:#0F172A;font-family:monospace;">%s</div>
                </div>
                <p style="margin:0 0 8px;font-size:13px;color:#475569;">Mã có hiệu lực trong <strong>%s phút</strong> và chỉ dùng một lần.</p>
                <p style="margin:0;font-size:12.5px;color:#64748B;">Nếu bạn không thực hiện yêu cầu này, hãy bỏ qua email và không chia sẻ mã cho bất kỳ ai.</p>
                """.formatted(escapeHtml(heading), escapeHtml(intro), escapeHtml(otp), escapeHtml(expires));

        String text = heading + "\n\n" + intro + "\n\nMã OTP: " + otp
                + "\nHiệu lực: " + expires + " phút.\nNếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email.";

        return new RenderedEmail(outbox.getToEmail(), subject, wrapLayout(subject, bodyHtml), text);
    }

    private RenderedEmail renderBookingConfirmed(EmailOutbox outbox, Map<String, Object> payload) {
        String code = str(payload.get("code"));
        String venueName = str(payload.get("venueName"));
        String resourceName = str(payload.get("resourceName"));
        String timeRange = formatTimeRange(payload.get("startAt"), payload.get("endAt"));
        String total = formatVnd(payload.get("priceTotal"));
        String deposit = formatVnd(payload.get("depositRequired"));
        String subject = nonBlank(outbox.getSubject(), "[ĐặtChỗ] Xác nhận đặt chỗ " + code);

        String bodyHtml = """
                <div style="display:inline-block;padding:4px 10px;border-radius:999px;background:#ECFDF5;color:#047857;font-size:12px;font-weight:700;margin-bottom:12px;">Đặt chỗ đã xác nhận</div>
                <h2 style="margin:0 0 12px;font-size:20px;color:#0F172A;">Vé đặt chỗ #%s</h2>
                <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:#334155;">Đơn đặt chỗ của bạn tại <strong>%s</strong> đã được xác nhận. Xuất trình mã đơn khi đến check-in tại quầy.</p>
                <table style="width:100%%;border-collapse:collapse;margin:16px 0;font-size:13.5px;color:#0F172A;">
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Mã đơn</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:700;font-family:monospace;">%s</td></tr>
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Cơ sở</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:600;">%s</td></tr>
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Sân / Phòng</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:600;">%s</td></tr>
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Thời gian</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:600;">%s</td></tr>
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Tổng tiền</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:700;">%s</td></tr>
                  <tr><td style="padding:8px 0;color:#64748B;">Tiền cọc yêu cầu</td><td style="padding:8px 0;text-align:right;font-weight:600;">%s</td></tr>
                </table>
                """.formatted(
                escapeHtml(code),
                escapeHtml(venueName),
                escapeHtml(code),
                escapeHtml(venueName),
                escapeHtml(resourceName),
                escapeHtml(timeRange),
                escapeHtml(total),
                escapeHtml(deposit)
        );

        String text = "Xác nhận đặt chỗ #" + code + "\nCơ sở: " + venueName
                + "\nSân/Phòng: " + resourceName
                + "\nThời gian: " + timeRange
                + "\nTổng tiền: " + total + " (Cọc: " + deposit + ")";

        return new RenderedEmail(outbox.getToEmail(), subject, wrapLayout(subject, bodyHtml), text);
    }

    private RenderedEmail renderBookingCancelled(EmailOutbox outbox, Map<String, Object> payload) {
        String code = str(payload.get("code"));
        String venueName = str(payload.get("venueName"));
        String resourceName = str(payload.get("resourceName"));
        String timeRange = formatTimeRange(payload.get("startAt"), payload.get("endAt"));
        String reason = str(payload.get("cancelReason"));
        String subject = nonBlank(outbox.getSubject(), "[ĐặtChỗ] Thông báo hủy đơn " + code);

        String reasonRow = reason.isEmpty() ? "" : """
                <tr><td style="padding:8px 0;color:#64748B;">Lý do hủy</td><td style="padding:8px 0;text-align:right;font-weight:600;color:#B91C1C;">%s</td></tr>
                """.formatted(escapeHtml(reason));

        String bodyHtml = """
                <div style="display:inline-block;padding:4px 10px;border-radius:999px;background:#FEF2F2;color:#B91C1C;font-size:12px;font-weight:700;margin-bottom:12px;">Đơn đã hủy</div>
                <h2 style="margin:0 0 12px;font-size:20px;color:#0F172A;">Thông báo hủy đơn #%s</h2>
                <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:#334155;">Đơn đặt chỗ của bạn tại <strong>%s</strong> đã được hủy và khung giờ đã được giải phóng.</p>
                <table style="width:100%%;border-collapse:collapse;margin:16px 0;font-size:13.5px;color:#0F172A;">
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Mã đơn</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:700;font-family:monospace;">%s</td></tr>
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Sân / Phòng</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:600;">%s</td></tr>
                  <tr><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;color:#64748B;">Thời gian</td><td style="padding:8px 0;border-bottom:1px solid #E2E8F0;text-align:right;font-weight:600;">%s</td></tr>
                  %s
                </table>
                """.formatted(
                escapeHtml(code),
                escapeHtml(venueName),
                escapeHtml(code),
                escapeHtml(resourceName),
                escapeHtml(timeRange),
                reasonRow
        );

        String text = "Thông báo hủy đơn #" + code + " tại " + venueName
                + "\nSân/Phòng: " + resourceName
                + "\nThời gian: " + timeRange
                + (reason.isEmpty() ? "" : "\nLý do: " + reason);

        return new RenderedEmail(outbox.getToEmail(), subject, wrapLayout(subject, bodyHtml), text);
    }

    private RenderedEmail renderStaffInvitation(EmailOutbox outbox, Map<String, Object> payload) {
        String tenantName = str(payload.get("tenantName"));
        String inviterName = nonBlank(str(payload.get("inviterName")), "Chủ cơ sở");
        String invitePath = str(payload.get("invitePath"));
        String inviteUrl = mailProperties.normalizedFrontendBaseUrl()
                + (invitePath.startsWith("/") ? invitePath : "/" + invitePath);
        String expiresAt = formatSingleInstant(payload.get("expiresAt"));
        String subject = nonBlank(outbox.getSubject(), "[ĐặtChỗ] Lời mời làm nhân viên tại " + tenantName);

        String bodyHtml = """
                <h2 style="margin:0 0 12px;font-size:20px;color:#0F172A;">Lời mời tham gia đội ngũ %s</h2>
                <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:#334155;"><strong>%s</strong> đã mời bạn làm nhân viên vận hành lịch đặt sân tại <strong>%s</strong> trên nền tảng ĐặtChỗ.</p>
                <div style="margin:24px 0;text-align:center;">
                  <a href="%s" style="display:inline-block;padding:12px 24px;border-radius:10px;background:#329DD2;color:#FFFFFF;font-size:14px;font-weight:700;text-decoration:none;">Chấp nhận lời mời</a>
                </div>
                <p style="margin:0 0 8px;font-size:12.5px;color:#64748B;">Liên kết có hiệu lực đến: <strong>%s</strong></p>
                <p style="margin:0;font-size:12px;color:#94A3B8;word-break:break-all;">Nếu nút không hoạt động, sao chép đường dẫn sau vào trình duyệt: %s</p>
                """.formatted(
                escapeHtml(tenantName),
                escapeHtml(inviterName),
                escapeHtml(tenantName),
                escapeHtml(inviteUrl),
                escapeHtml(expiresAt),
                escapeHtml(inviteUrl)
        );

        String text = inviterName + " đã mời bạn làm nhân viên tại " + tenantName
                + ".\nMở đường dẫn để chấp nhận: " + inviteUrl
                + "\nHiệu lực đến: " + expiresAt;

        return new RenderedEmail(outbox.getToEmail(), subject, wrapLayout(subject, bodyHtml), text);
    }

    private RenderedEmail renderGeneric(EmailOutbox outbox, Map<String, Object> payload) {
        String subject = nonBlank(outbox.getSubject(), "[ĐặtChỗ] Thông báo từ hệ thống");
        StringBuilder rows = new StringBuilder();
        StringBuilder text = new StringBuilder(subject).append("\n\n");
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            rows.append("<p style=\"margin:4px 0;font-size:13.5px;color:#334155;\"><strong>")
                    .append(escapeHtml(entry.getKey()))
                    .append(":</strong> ")
                    .append(escapeHtml(str(entry.getValue())))
                    .append("</p>");
            text.append(entry.getKey()).append(": ").append(str(entry.getValue())).append("\n");
        }
        return new RenderedEmail(outbox.getToEmail(), subject, wrapLayout(subject, rows.toString()), text.toString());
    }

    private String wrapLayout(String title, String contentHtml) {
        return """
                <!DOCTYPE html>
                <html lang="vi">
                <head><meta charset="UTF-8"><title>%s</title></head>
                <body style="margin:0;padding:24px;background:#F8FAFC;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;">
                  <div style="max-width:560px;margin:0 auto;background:#FFFFFF;border:1px solid #E2E8F0;border-radius:16px;overflow:hidden;">
                    <div style="padding:20px 28px;background:#0F172A;color:#FFFFFF;font-size:18px;font-weight:800;letter-spacing:-0.02em;">
                      Đặt<span style="color:#329DD2;">Chỗ</span>
                    </div>
                    <div style="padding:28px;">
                      %s
                    </div>
                    <div style="padding:16px 28px;background:#F8FAFC;border-top:1px solid #E2E8F0;font-size:12px;color:#64748B;">
                      Email tự động từ hệ thống ĐặtChỗ — Lịch trực tuyến cho sân thể thao &amp; phòng học nhóm.
                    </div>
                  </div>
                </body>
                </html>
                """.formatted(escapeHtml(title), contentHtml);
    }

    private static String formatTimeRange(Object startObj, Object endObj) {
        String startRaw = str(startObj);
        String endRaw = str(endObj);
        if (startRaw.isEmpty()) return "—";
        try {
            Instant s = Instant.parse(startRaw);
            String startFormatted = VN_DATE_TIME.format(s.atZone(VN_ZONE));
            if (endRaw.isEmpty()) return startFormatted;
            Instant e = Instant.parse(endRaw);
            return VN_TIME_ONLY.format(s.atZone(VN_ZONE)) + " – " + VN_DATE_TIME.format(e.atZone(VN_ZONE));
        } catch (Exception ignored) {
            return startRaw + (endRaw.isEmpty() ? "" : " – " + endRaw);
        }
    }

    private static String formatSingleInstant(Object rawObj) {
        String raw = str(rawObj);
        if (raw.isEmpty()) return "—";
        try {
            return VN_DATE_TIME.format(Instant.parse(raw).atZone(VN_ZONE));
        } catch (Exception ignored) {
            return raw;
        }
    }

    private static String formatVnd(Object rawObj) {
        if (rawObj == null) return "0đ";
        try {
            long val = rawObj instanceof Number num ? num.longValue() : Long.parseLong(rawObj.toString().trim());
            NumberFormat nf = NumberFormat.getInstance(Locale.forLanguageTag("vi-VN"));
            return nf.format(val) + "đ";
        } catch (Exception ignored) {
            return rawObj + "đ";
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String nonBlank(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary.trim() : fallback;
    }

    static String escapeHtml(String input) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder out = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
