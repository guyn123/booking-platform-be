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
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Đã xảy ra lỗi hệ thống");

    private final HttpStatus status;
    private final String code;
    private final String defaultMessage;
}
