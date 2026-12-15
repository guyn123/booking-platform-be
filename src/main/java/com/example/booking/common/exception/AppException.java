package com.example.booking.common.exception;

import lombok.Getter;

/**
 * Ngoại lệ nghiệp vụ có gắn ErrorCode chuẩn hóa.
 */
@Getter
public class AppException extends RuntimeException {

    private final ErrorCode errorCode;

    public AppException(ErrorCode errorCode) {
        super(errorCode.getDefaultMessage());
        this.errorCode = errorCode;
    }

    public AppException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
