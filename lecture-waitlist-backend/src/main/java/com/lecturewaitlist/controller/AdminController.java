package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端接口（0-2 仅用于演示 403 门禁：admin-only）。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(Map.of(
                "status", "UP",
                "scope", "admin"
        ));
    }
}
