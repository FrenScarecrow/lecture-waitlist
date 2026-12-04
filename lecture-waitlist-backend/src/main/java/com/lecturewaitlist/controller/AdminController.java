package com.lecturewaitlist.controller;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistOrderView;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.RegistrationExportService;
import com.lecturewaitlist.service.WaitlistAuditService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;

/**
 * 管理端接口（规则 14：/api/admin/** 由 SecurityConfig hasRole(admin) 门禁）。
 * 0-2：GET /health 演示 403 门禁；1-1：POST /lectures 发布讲座；
 * 2-5：GET /lectures/{id}/waitlist-audit?at= 只读回放候补顺序审计；
 * 3-2：GET /lectures/{id}/registrations.csv 导出报名名单。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LectureService lectureService;
    private final WaitlistAuditService waitlistAuditService;
    private final RegistrationExportService registrationExportService;

    public AdminController(LectureService lectureService, WaitlistAuditService waitlistAuditService,
                           RegistrationExportService registrationExportService) {
        this.lectureService = lectureService;
        this.waitlistAuditService = waitlistAuditService;
        this.registrationExportService = registrationExportService;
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
}
