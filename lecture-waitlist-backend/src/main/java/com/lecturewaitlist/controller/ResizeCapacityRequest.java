package com.lecturewaitlist.controller;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 容量调整请求体（3-1，FR-12）：{@code capacity} 必填且 ≥1，
 * 缺失 / 非整数 / 小于 1 由 Bean Validation 映射为 422 {@code VALIDATION_ERROR}（规则 8）。
 */
public record ResizeCapacityRequest(
        @NotNull(message = "容量不能为空")
        @Min(value = 1, message = "容量必须大于 0")
        Integer capacity) {
}
