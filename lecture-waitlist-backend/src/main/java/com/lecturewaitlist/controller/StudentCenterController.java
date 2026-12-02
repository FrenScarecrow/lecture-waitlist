package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.MyRegistrationItem;
import com.lecturewaitlist.domain.MyWaitlistItem;
import com.lecturewaitlist.domain.NotificationListView;
import com.lecturewaitlist.service.StudentCenterService;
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
 * 0-3 学生个人中心接口（规则 1：Controller 只取参/调 Service/返回）。
 * 数据范围只由会话中的 {@code UserPrincipal.id()} 决定，不接收前端传入的 studentId；
 * {@code /api/student/**} 由 SecurityConfig 限定 hasRole("student")（规则 14）。
 */
@RestController
@RequestMapping("/api/student")
public class StudentCenterController {

    private final StudentCenterService studentCenterService;

    public StudentCenterController(StudentCenterService studentCenterService) {
        this.studentCenterService = studentCenterService;
    }

    @GetMapping("/registrations")
    public ApiResponse<List<MyRegistrationItem>> registrations(Authentication authentication) {
        return ApiResponse.ok(studentCenterService.registrations(principalId(authentication)));
    }

    @GetMapping("/waitlist")
    public ApiResponse<List<MyWaitlistItem>> waitlist(Authentication authentication) {
        return ApiResponse.ok(studentCenterService.waitlist(principalId(authentication)));
    }

    @GetMapping("/notifications")
    public ApiResponse<NotificationListView> notifications(Authentication authentication) {
        return ApiResponse.ok(studentCenterService.notifications(principalId(authentication)));
    }

    @PostMapping("/notifications/{id}/read")
    public ApiResponse<Integer> markRead(@PathVariable("id") Long id, Authentication authentication) {
        return ApiResponse.ok(studentCenterService.markRead(id, principalId(authentication)));
    }

    private static Long principalId(Authentication authentication) {
        // 学生身份从 session 解析（规则 14）；SecurityConfig 保证此处 principal 为已认证用户。
        if (authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            throw new BizException("UNAUTHORIZED", "未认证或会话已失效", HttpStatus.UNAUTHORIZED);
        }
        return principal.id();
    }
}
