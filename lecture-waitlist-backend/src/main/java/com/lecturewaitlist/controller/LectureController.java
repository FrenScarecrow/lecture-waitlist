package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 1-2 学生端讲座列表 / 1-3 报名（规则 1：Controller 只取参/校验/调 Service/返回）。
 * 落在 {@code /api/**}；报名接口由 SecurityConfig 限定 hasRole("student")（规则 14）。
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

    @PostMapping("/{id}/register")
    public ApiResponse<Void> register(@PathVariable("id") Long id, Authentication authentication) {
        // 学生身份从 session 解析（规则 14）；SecurityConfig 保证此处 principal 为已认证学生。
        if (authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            throw new BizException("UNAUTHORIZED", "未认证或会话已失效", HttpStatus.UNAUTHORIZED);
        }
        lectureService.register(id, principal.id());
        return ApiResponse.ok();
    }
}
