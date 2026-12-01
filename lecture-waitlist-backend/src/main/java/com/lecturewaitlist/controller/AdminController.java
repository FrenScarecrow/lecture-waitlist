package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistOrderView;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.WaitlistAuditService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * 管理端接口（规则 14：/api/admin/** 由 SecurityConfig hasRole(admin) 门禁）。
 * 0-2：GET /health 演示 403 门禁；1-1：POST /lectures 发布讲座；
 * 2-5：GET /lectures/{id}/waitlist-audit?at= 只读回放候补顺序审计。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LectureService lectureService;
    private final WaitlistAuditService waitlistAuditService;

    public AdminController(LectureService lectureService, WaitlistAuditService waitlistAuditService) {
        this.lectureService = lectureService;
        this.waitlistAuditService = waitlistAuditService;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(Map.of(
                "status", "UP",
                "scope", "admin"
        ));
    }

    @PostMapping("/lectures")
    public ApiResponse<Lecture> createLecture(@Valid @RequestBody CreateLectureRequest request) {
        return ApiResponse.ok(lectureService.create(request));
    }

    /**
     * 2-5 候补顺序审计：{@code at} 缺省取当前时刻（UTC，规则 7）；非法时间由全局异常映射为 400 {@code VALIDATION_ERROR}。
     */
    @GetMapping("/lectures/{id}/waitlist-audit")
    public ApiResponse<WaitlistOrderView> waitlistAudit(
            @PathVariable("id") Long id,
            @RequestParam(value = "at", required = false) Instant at) {
        return ApiResponse.ok(waitlistAuditService.reconstruct(id, at));
    }
}
