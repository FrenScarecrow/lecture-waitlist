package com.lecturewaitlist.common;

/**
 * 统一响应 envelope：{ code, message, data }。
 * 成功 code 固定为 "OK"，业务拒绝走 {@link BizException} + 全局异常映射。
 */
public record ApiResponse<T>(String code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "success", data);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>("OK", "success", null);
    }

    public static ApiResponse<Void> error(String code, String message) {
        return new ApiResponse<>(code, message, null);
    }
}
