package com.example.booking.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Danh mục mã lỗi nghiệp vụ dùng chung toàn hệ thống.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Dữ liệu đầu vào không hợp lệ"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Bạn chưa đăng nhập hoặc token không hợp lệ"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN", "Bạn không có quyền thực hiện thao tác này"),
    ACCOUNT_LOCKED(HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "Tài khoản đã bị khóa"),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Email chưa được xác thực"),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS", "Email đã được sử dụng"),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy người dùng"),
    OTP_NOT_FOUND(HttpStatus.NOT_FOUND, "OTP_NOT_FOUND", "Không tìm thấy mã OTP hợp lệ"),
    OTP_EXPIRED(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "Mã OTP đã hết hạn"),
    OTP_INVALID(HttpStatus.BAD_REQUEST, "OTP_INVALID", "Mã OTP không chính xác"),
    OTP_MAX_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "OTP_MAX_ATTEMPTS", "Đã vượt quá số lần nhập mã OTP cho phép"),
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "Refresh token không hợp lệ"),
    REFRESH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_EXPIRED", "Refresh token đã hết hạn hoặc bị thu hồi"),
    TENANT_NOT_FOUND(HttpStatus.NOT_FOUND, "TENANT_NOT_FOUND", "Không tìm thấy thông tin tổ chức"),
    TENANT_ALREADY_EXISTS(HttpStatus.CONFLICT, "TENANT_ALREADY_EXISTS", "Tài khoản đã gắn với một tổ chức"),
    PLAN_NOT_FOUND(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy gói dịch vụ"),
    PLAN_CODE_ALREADY_EXISTS(HttpStatus.CONFLICT, "PLAN_CODE_ALREADY_EXISTS", "Mã gói dịch vụ đã tồn tại"),
    PLAN_IN_USE(HttpStatus.CONFLICT, "PLAN_IN_USE", "Gói dịch vụ đang được sử dụng hoặc là gói mặc định nên không thể vô hiệu hóa/xóa"),
    INVALID_PLAN_CONFIG(HttpStatus.BAD_REQUEST, "INVALID_PLAN_CONFIG", "Cấu hình gói dịch vụ không hợp lệ"),
    VENUE_NOT_FOUND(HttpStatus.NOT_FOUND, "VENUE_NOT_FOUND", "Không tìm thấy cơ sở"),
    VENUE_SLUG_ALREADY_EXISTS(HttpStatus.CONFLICT, "VENUE_SLUG_ALREADY_EXISTS", "Đường dẫn (slug) cơ sở đã được sử dụng"),
    INVALID_OPENING_HOURS(HttpStatus.BAD_REQUEST, "INVALID_OPENING_HOURS", "Khung giờ mở cửa không hợp lệ"),
    INVALID_COORDINATES(HttpStatus.BAD_REQUEST, "INVALID_COORDINATES", "Tọa độ địa lý không hợp lệ"),
    RESOURCE_TYPE_NOT_FOUND(HttpStatus.NOT_FOUND, "RESOURCE_TYPE_NOT_FOUND", "Không tìm thấy loại tài nguyên"),
    RESOURCE_TYPE_CODE_ALREADY_EXISTS(HttpStatus.CONFLICT, "RESOURCE_TYPE_CODE_ALREADY_EXISTS", "Mã loại tài nguyên đã tồn tại"),
    RESOURCE_TYPE_IN_USE(HttpStatus.CONFLICT, "RESOURCE_TYPE_IN_USE", "Loại tài nguyên đang được sử dụng bởi sân hoặc phòng"),
    INVALID_SLOT_MINUTES(HttpStatus.BAD_REQUEST, "INVALID_SLOT_MINUTES", "Thời lượng khung giờ phải là 15, 30, 45, 60, 90 hoặc 120 phút"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Không tìm thấy tài nguyên (sân/phòng)"),
    RESOURCE_NAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "RESOURCE_NAME_ALREADY_EXISTS", "Tên tài nguyên đã tồn tại trong cơ sở này"),
    RESOURCE_LIMIT_EXCEEDED(HttpStatus.FORBIDDEN, "RESOURCE_LIMIT_EXCEEDED", "Đã đạt giới hạn số lượng tài nguyên đang hoạt động của gói dịch vụ"),
    REPORTS_NOT_INCLUDED_IN_PLAN(HttpStatus.FORBIDDEN, "REPORTS_NOT_INCLUDED_IN_PLAN", "Gói dịch vụ hiện tại chưa bao gồm tính năng báo cáo thống kê. Vui lòng nâng cấp gói để sử dụng"),
    RESOURCE_IN_USE(HttpStatus.CONFLICT, "RESOURCE_IN_USE", "Tài nguyên đang có lịch đặt nên không thể xóa"),
    POLICY_NOT_FOUND(HttpStatus.NOT_FOUND, "POLICY_NOT_FOUND", "Không tìm thấy chính sách đặt chỗ"),
    INVALID_BOOKING_POLICY(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_POLICY", "Cấu hình chính sách đặt chỗ không hợp lệ"),
    PRICING_RULE_NOT_FOUND(HttpStatus.NOT_FOUND, "PRICING_RULE_NOT_FOUND", "Không tìm thấy quy tắc giá phù hợp"),
    INVALID_PRICING_RULE(HttpStatus.BAD_REQUEST, "INVALID_PRICING_RULE", "Quy tắc giá không hợp lệ"),
    SLOT_ALREADY_TAKEN(HttpStatus.CONFLICT, "SLOT_ALREADY_TAKEN", "Khung giờ này đã có người giữ chỗ hoặc đặt trước"),
    INVALID_BOOKING_TIME(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_TIME", "Khung giờ đặt chỗ không hợp lệ"),
    OUTSIDE_OPENING_HOURS(HttpStatus.BAD_REQUEST, "OUTSIDE_OPENING_HOURS", "Khung giờ nằm ngoài giờ mở cửa của cơ sở"),
    BOOKING_POLICY_VIOLATION(HttpStatus.BAD_REQUEST, "BOOKING_POLICY_VIOLATION", "Yêu cầu đặt chỗ không đáp ứng chính sách của cơ sở"),
    BOOKING_NOT_FOUND(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Không tìm thấy đơn đặt chỗ"),
    INVALID_HOLD_TOKEN(HttpStatus.FORBIDDEN, "INVALID_HOLD_TOKEN", "Mã phiên giữ chỗ không hợp lệ"),
    HOLD_EXPIRED(HttpStatus.CONFLICT, "HOLD_EXPIRED", "Phiên giữ chỗ đã hết hạn, vui lòng chọn lại khung giờ"),
    BOOKING_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "BOOKING_ALREADY_CONFIRMED", "Đơn đặt chỗ đã được xác nhận trước đó"),
    BOOKING_ALREADY_CHECKED_IN(HttpStatus.CONFLICT, "BOOKING_ALREADY_CHECKED_IN", "Đơn đặt chỗ đã được check-in trước đó"),
    BOOKING_ALREADY_CANCELLED(HttpStatus.CONFLICT, "BOOKING_ALREADY_CANCELLED", "Đơn đặt chỗ đã được hủy trước đó"),
    INVALID_BOOKING_STATUS(HttpStatus.CONFLICT, "INVALID_BOOKING_STATUS", "Trạng thái đơn đặt chỗ không cho phép thực hiện thao tác này"),
    CANCELLATION_DEADLINE_PASSED(HttpStatus.BAD_REQUEST, "CANCELLATION_DEADLINE_PASSED", "Đã quá thời hạn hủy đơn miễn phí"),
    VENUE_BANK_NOT_CONFIGURED(HttpStatus.BAD_REQUEST, "VENUE_BANK_NOT_CONFIGURED", "Cơ sở chưa cấu hình tài khoản ngân hàng nhận thanh toán"),
    INVALID_BANK_ACCOUNT(HttpStatus.BAD_REQUEST, "INVALID_BANK_ACCOUNT", "Thông tin tài khoản ngân hàng không hợp lệ"),
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Không tìm thấy giao dịch thanh toán"),
    INVALID_PAYMENT_AMOUNT(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_AMOUNT", "Số tiền thanh toán không hợp lệ"),
    INVALID_PAYMENT_METHOD(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_METHOD", "Phương thức thanh toán không hợp lệ cho giao dịch này"),
    PAYMENT_METHOD_NOT_CONFIGURED(HttpStatus.BAD_REQUEST, "PAYMENT_METHOD_NOT_CONFIGURED", "Cổng thanh toán chưa được cấu hình trên hệ thống"),
    PAYMENT_PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "PAYMENT_PROVIDER_ERROR", "Không thể khởi tạo giao dịch với cổng thanh toán, vui lòng thử lại"),
    DEPOSIT_PAYMENT_REQUIRED(HttpStatus.BAD_REQUEST, "DEPOSIT_PAYMENT_REQUIRED", "Đơn đặt chỗ yêu cầu thanh toán cọc trước khi xác nhận"),
    INVALID_PAYMENT_STATUS(HttpStatus.CONFLICT, "INVALID_PAYMENT_STATUS", "Trạng thái giao dịch thanh toán không cho phép thực hiện thao tác này"),
    DUPLICATE_PAYMENT_REFERENCE(HttpStatus.CONFLICT, "DUPLICATE_PAYMENT_REFERENCE", "Mã tham chiếu giao dịch thanh toán đã được ghi nhận trước đó"),
    INVALID_WEBHOOK_SIGNATURE(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_SIGNATURE", "Chữ ký xác thực webhook thanh toán không hợp lệ"),
    CUSTOMER_BLOCKED(HttpStatus.FORBIDDEN, "CUSTOMER_BLOCKED", "Thông tin liên hệ này đang bị hạn chế đặt chỗ tại cơ sở này"),
    CUSTOMER_FLAG_NOT_FOUND(HttpStatus.NOT_FOUND, "CUSTOMER_FLAG_NOT_FOUND", "Không tìm thấy thông tin cờ khách hàng"),
    CUSTOMER_FLAG_ALREADY_EXISTS(HttpStatus.CONFLICT, "CUSTOMER_FLAG_ALREADY_EXISTS", "Email hoặc số điện thoại này đã nằm trong danh sách khách lưu ý của cơ sở"),
    INVITATION_NOT_FOUND(HttpStatus.NOT_FOUND, "INVITATION_NOT_FOUND", "Không tìm thấy lời mời nhân viên hoặc liên kết không hợp lệ"),
    INVITATION_EXPIRED(HttpStatus.CONFLICT, "INVITATION_EXPIRED", "Lời mời nhân viên đã hết hạn, vui lòng yêu cầu chủ cơ sở gửi lại"),
    INVITATION_ALREADY_ACCEPTED(HttpStatus.CONFLICT, "INVITATION_ALREADY_ACCEPTED", "Lời mời nhân viên này đã được chấp nhận trước đó"),
    INVITATION_ALREADY_PENDING(HttpStatus.CONFLICT, "INVITATION_ALREADY_PENDING", "Email này đang có lời mời nhân viên chưa hết hạn"),
    STAFF_EMAIL_CONFLICT(HttpStatus.CONFLICT, "STAFF_EMAIL_CONFLICT", "Email này đã thuộc tổ chức hoặc không thể gắn làm nhân viên"),
    STAFF_NOT_FOUND(HttpStatus.NOT_FOUND, "STAFF_NOT_FOUND", "Không tìm thấy nhân viên thuộc tổ chức của bạn"),
    IMAGE_NOT_FOUND(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Không tìm thấy hình ảnh"),
    INVALID_IMAGE_FILE(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_FILE", "File ảnh không hợp lệ; chỉ hỗ trợ JPEG, PNG hoặc WebP tối đa 5MB"),
    IMAGE_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST, "IMAGE_LIMIT_EXCEEDED", "Cơ sở đã đạt giới hạn số lượng hình ảnh tối đa"),
    IMAGE_STORAGE_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "IMAGE_STORAGE_ERROR", "Không thể lưu trữ hoặc đọc file hình ảnh"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Dữ liệu đã thay đổi ở phiên khác, vui lòng tải lại"),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", "Bạn gửi yêu cầu quá nhanh. Vui lòng thử lại sau ít phút"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Đã xảy ra lỗi hệ thống");

    private final HttpStatus status;
    private final String code;
    private final String defaultMessage;
}
