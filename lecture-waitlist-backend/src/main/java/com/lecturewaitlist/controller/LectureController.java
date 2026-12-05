package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 1-2 学生端讲座列表 / 1-3 报名 / 1-4 取消报名 / 2-1 加入候补 / 2-4 退出候补 / 名额转让
 * （规则 1：Controller 只取参/校验/调 Service/返回）。
 * 落在 {@code /api/**}；报名/取消/加入候补/退出候补/转让接口由 SecurityConfig 限定 hasRole("student")（规则 14）。
 */
@RestController
@RequestMapping("/api/lectures")
public class LectureController {

    private final LectureService lectureService;

    public LectureController(LectureService lectureService) {
        this.lectureService = lectureService;
    }

    @GetMapping
    public ApiResponse<List<LectureListItem>> list(Authentication authentication) {
        // 列表增返回 registered（当前学生是否已报名），需当前用户 id（1-4）。
        return ApiResponse.ok(lectureService.list(principalId(authentication)));
    }

    @PostMapping("/{id}/register")
    public ApiResponse<Void> register(@PathVariable("id") Long id, Authentication authentication) {
        lectureService.register(id, principalId(authentication));
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Void> cancel(@PathVariable("id") Long id, Authentication authentication) {
        lectureService.cancelRegistration(id, principalId(authentication));
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/join-waitlist")
    public ApiResponse<Integer> joinWaitlist(@PathVariable("id") Long id, Authentication authentication) {
        return ApiResponse.ok(lectureService.joinWaitlist(id, principalId(authentication)));
    }

    @PostMapping("/{id}/leave-waitlist")
    public ApiResponse<Void> leaveWaitlist(@PathVariable("id") Long id, Authentication authentication) {
        lectureService.leaveWaitlist(id, principalId(authentication));
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/transfer")
    public ApiResponse<Void> transfer(@PathVariable("id") Long id,
                                      @Valid @RequestBody TransferRegistrationRequest request,
                                      Authentication authentication) {
        lectureService.transferRegistration(id, principalId(authentication), request.targetUsername());
        return ApiResponse.ok();
    }

    private static Long principalId(Authentication authentication) {
        // 学生身份从 session 解析（规则 14）；SecurityConfig 保证此处 principal 为已认证用户。
        if (authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            throw new BizException("UNAUTHORIZED", "未认证或会话已失效", HttpStatus.UNAUTHORIZED);
        }
        return principal.id();
    }
}
