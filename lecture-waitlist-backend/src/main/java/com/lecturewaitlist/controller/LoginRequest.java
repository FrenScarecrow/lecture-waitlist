package com.lecturewaitlist.controller;

import jakarta.validation.constraints.NotBlank;

/**
 * JSON 登录请求体。
 */
public record LoginRequest(
        @NotBlank(message = "用户名不能为空") String username,
        @NotBlank(message = "密码不能为空") String password) {
}
