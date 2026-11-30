package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.service.LectureService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端接口（规则 14：/api/admin/** 由 SecurityConfig hasRole(admin) 门禁）。
 * 0-2：GET /health 演示 403 门禁；1-1：POST /lectures 发布讲座。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LectureService lectureService;

    public AdminController(LectureService lectureService) {
        this.lectureService = lectureService;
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
}
