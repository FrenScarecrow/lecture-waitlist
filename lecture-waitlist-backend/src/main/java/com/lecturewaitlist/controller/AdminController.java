package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.AdminLectureOverviewItem;
import com.lecturewaitlist.domain.AuditLogPage;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.ResizeCapacityResult;
import com.lecturewaitlist.domain.WaitlistOrderView;
import com.lecturewaitlist.service.AdminLectureOverviewService;
import com.lecturewaitlist.service.AuditLogQueryService;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.RegistrationExportService;
import com.lecturewaitlist.service.UserPrincipal;
import com.lecturewaitlist.service.WaitlistAuditService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 管理端接口（规则 14：/api/admin/** 由 SecurityConfig hasRole(admin) 门禁）。
 * 0-2：GET /health 演示 403 门禁；1-1：POST /lectures 发布讲座；
 * 2-5：GET /lectures/{id}/waitlist-audit?at= 只读回放候补顺序审计；
 * 3-1：PUT /lectures/{id}/capacity 调整容量（扩容按候补顺序补位、缩容移入 front 候补）；
 * 3-2：GET /lectures/{id}/registrations.csv 导出报名名单；
 * 3-3：GET /audit-logs 只读查看关键操作日志（游标分页）；
 * 4-1：GET /lectures 只读讲座总览（含已结束，含报名/候补计数）。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LectureService lectureService;
    private final WaitlistAuditService waitlistAuditService;
    private final RegistrationExportService registrationExportService;
    private final AuditLogQueryService auditLogQueryService;
    private final AdminLectureOverviewService adminLectureOverviewService;

    public AdminController(LectureService lectureService, WaitlistAuditService waitlistAuditService,
                           RegistrationExportService registrationExportService,
                           AuditLogQueryService auditLogQueryService,
                           AdminLectureOverviewService adminLectureOverviewService) {
        this.lectureService = lectureService;
        this.waitlistAuditService = waitlistAuditService;
        this.registrationExportService = registrationExportService;
        this.auditLogQueryService = auditLogQueryService;
        this.adminLectureOverviewService = adminLectureOverviewService;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(Map.of(
                "status", "UP",
                "scope", "admin"
        ));
    }

    @PostMapping("/lectures")
    public ApiResponse<Lecture> createLecture(@Valid @RequestBody CreateLectureRequest request,
                                             Authentication authentication) {
        return ApiResponse.ok(lectureService.create(principalId(authentication), request));
    }

    /**
     * 4-1 讲座总览：只读返回全部讲座（含已结束），按 {@code start_at DESC, id DESC}，
     * 含 id/标题/起止时间/容量/派生状态/报名数/候补数；无数据返回 {@code data: []}。
     */
    @GetMapping("/lectures")
    public ApiResponse<List<AdminLectureOverviewItem>> lectures() {
        return ApiResponse.ok(adminLectureOverviewService.list());
    }

    /**
     * 3-1 容量调整：{@code capacity} 缺失 / 非整数 / 小于 1 由 Bean Validation 映射为 422；
     * 窗口外 409 {@code CAPACITY_WINDOW_CLOSED}、讲座不存在 404 {@code NOT_FOUND}。
     */
    @PutMapping("/lectures/{id}/capacity")
    public ApiResponse<ResizeCapacityResult> resizeCapacity(@PathVariable("id") Long id,
                                                           @Valid @RequestBody ResizeCapacityRequest request,
                                                           Authentication authentication) {
        return ApiResponse.ok(
                lectureService.resizeCapacity(principalId(authentication), id, request.capacity()));
    }

    /**
     * 3-3 关键操作日志：只读游标分页；{@code limit} 缺省 100、由 Service 夹取到 [1,200]。
     */
    @GetMapping("/audit-logs")
    public ApiResponse<AuditLogPage> auditLogs(
            @RequestParam(value = "lectureId", required = false) Long lectureId,
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "cursor", required = false) Long cursor,
            @RequestParam(value = "limit", defaultValue = "100") Integer limit) {
        return ApiResponse.ok(auditLogQueryService.list(lectureId, action, cursor, limit));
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

    /**
     * 3-2 报名名单导出：先判讲座存在（404 在写响应头前抛出），再设置附件响应头并流式写 CSV。
     * 成功时不返回 envelope；失败仍由全局异常映射为统一 envelope（规则 8）。
     */
    @GetMapping("/lectures/{id}/registrations.csv")
    public void exportRegistrations(@PathVariable("id") Long id, HttpServletResponse response)
            throws IOException {
        registrationExportService.assertLectureExists(id);
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"lecture-" + id + "-registrations.csv\"");
        try {
            registrationExportService.writeCsv(id, response.getOutputStream());
        } catch (IOException | RuntimeException e) {
            // 取数/写流失败：未提交时清掉 attachment 相关头，确保全局 500 以 JSON 返回而非被当 CSV 下载。
            if (!response.isCommitted()) {
                response.reset();
            }
            throw e;
        }
    }

    private static Long principalId(Authentication authentication) {
        // 管理员身份从 session 解析（规则 14）；SecurityConfig 保证此处 principal 为已认证用户。
        if (authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            throw new BizException("UNAUTHORIZED", "未认证或会话已失效", HttpStatus.UNAUTHORIZED);
        }
        return principal.id();
    }
}
