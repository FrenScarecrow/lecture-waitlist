package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
import com.lecturewaitlist.domain.AuditLogPage;
import com.lecturewaitlist.domain.AuditLogView;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.AdminLectureOverviewService;
import com.lecturewaitlist.service.AuditLogQueryService;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.RegistrationExportService;
import com.lecturewaitlist.service.UserPrincipal;
import com.lecturewaitlist.service.WaitlistAuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/admin/audit-logs HTTP 契约切片测试（3-3）。
 * 覆盖：200 envelope + nextCursor、参数透传（lectureId/action/cursor/limit）、404、403 student、401 未认证、400 非数字参数。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, AuditLogControllerTest.TestConfig.class})
class AuditLogControllerTest {

    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LectureService lectureService;

    @MockitoBean
    private WaitlistAuditService waitlistAuditService;

    @MockitoBean
    private RegistrationExportService registrationExportService;

    @MockitoBean
    private AuditLogQueryService auditLogQueryService;

    @MockitoBean
    private AdminLectureOverviewService adminLectureOverviewService;

    // @MapperScan 注册的 MapperFactoryBean 在切片中仍需占位，避免缺 SqlSessionFactory 拉起失败。
    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private LectureMapper lectureMapper;

    @MockitoBean
    private RegistrationMapper registrationMapper;

    @MockitoBean
    private WaitlistMapper waitlistMapper;

    @MockitoBean
    private NotificationMapper notificationMapper;

    @MockitoBean
    private AuditLogMapper auditLogMapper;

    @Test
    void returnsPageInEnvelopeWithNextCursor() throws Exception {
        AuditLogView row = new AuditLogView(
                9L, T1, null, "system", null, null, 1L, "数据库原理",
                "promote", 1, "front", T1, null, "{\"id\":1}");
        when(auditLogQueryService.list(any(), any(), any(), any()))
                .thenReturn(new AuditLogPage(List.of(row), 9L));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(9))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-12-01T07:00:00Z"))
                .andExpect(jsonPath("$.data.items[0].actorType").value("system"))
                .andExpect(jsonPath("$.data.items[0].actorUsername").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].lectureTitle").value("数据库原理"))
                .andExpect(jsonPath("$.data.items[0].action").value("promote"))
                .andExpect(jsonPath("$.data.items[0].seq").value(1))
                .andExpect(jsonPath("$.data.nextCursor").value(9));
    }

    @Test
    void passesQueryParametersToService() throws Exception {
        when(auditLogQueryService.list(1L, "join", 9L, 5))
                .thenReturn(new AuditLogPage(List.of(), null));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("lectureId", "1")
                        .param("action", "join")
                        .param("cursor", "9")
                        .param("limit", "5")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        verify(auditLogQueryService).list(1L, "join", 9L, 5);
    }

    @Test
    void defaultLimitIs100() throws Exception {
        when(auditLogQueryService.list(null, null, null, 100))
                .thenReturn(new AuditLogPage(List.of(), null));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk());

        verify(auditLogQueryService).list(null, null, null, 100);
    }

    @Test
    void nonexistentLectureReturns404() throws Exception {
        when(auditLogQueryService.list(any(), any(), any(), any()))
                .thenThrow(new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("lectureId", "404")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void nonNumericLimitReturns400() throws Exception {
        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("limit", "abc")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void studentAccessReturns403() throws Exception {
        mockMvc.perform(get("/api/admin/audit-logs")
                        .with(SecurityMockMvcRequestPostProcessors.user("20260001").roles("student")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/admin/audit-logs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @TestConfiguration
    static class TestConfig {

        @Bean
        UserDetailsService userDetailsService() {
            return username -> {
                if ("admin".equals(username)) {
                    return new UserPrincipal(1L, "admin", "unused", "助教", "admin");
                }
                throw new UsernameNotFoundException("用户不存在: " + username);
            };
        }
    }
}
