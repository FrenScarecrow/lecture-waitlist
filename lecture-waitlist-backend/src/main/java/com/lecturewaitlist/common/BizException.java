package com.lecturewaitlist.common;

import org.springframework.http.HttpStatus;

/**
 * 业务异常：携带错误码与建议 HTTP 状态，由 {@link GlobalExceptionHandler} 统一映射。
 */
public class BizException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    public BizException(String code, String message, HttpStatus status) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
