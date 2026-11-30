package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.service.LectureService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 1-2 学生端讲座列表（规则 1：Controller 只取参/校验/调 Service/返回）。
 * 落在 {@code /api/**}，SecurityConfig 已 authenticated（学生/管理员皆可）。
 */
@RestController
@RequestMapping("/api/lectures")
public class LectureController {

    private final LectureService lectureService;

    public LectureController(LectureService lectureService) {
        this.lectureService = lectureService;
    }

    @GetMapping
    public ApiResponse<List<LectureListItem>> list() {
        return ApiResponse.ok(lectureService.list());
    }
}
