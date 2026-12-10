package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
import com.lecturewaitlist.domain.WaitlistOrderEntry;
import com.lecturewaitlist.domain.WaitlistOrderView;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/admin/lectures/{id}/waitlist-audit HTTP 契约切片测试（2-5）。
 * 覆盖：200 契约与 at 解析、at 缺省传 null、404、400 非法 at、403 student、401 未认证。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, WaitlistAuditControllerTest.TestConfig.class})
class WaitlistAuditControllerTest {

    private static final Instant AT = Instant.parse("2026-12-01T08:00:00Z");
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
    void auditReturnsOrderedEntriesInEnvelope() throws Exception {
        when(waitlistAuditService.reconstruct(1L, AT)).thenReturn(new WaitlistOrderView(1L, AT, List.of(
                new WaitlistOrderEntry(1, 101L, "20260101", "学生一", "front", T1, T1),
                new WaitlistOrderEntry(2, 102L, "20260102", "学生二", "normal", T1, T1))));

        mockMvc.perform(get("/api/admin/lectures/1/waitlist-audit")
                        .param("at", "2026-12-01T08:00:00Z")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.lectureId").value(1))
                .andExpect(jsonPath("$.data.at").value("2026-12-01T08:00:00Z"))
                .andExpect(jsonPath("$.data.entries.length()").value(2))
                .andExpect(jsonPath("$.data.entries[0].seq").value(1))
                .andExpect(jsonPath("$.data.entries[0].studentId").value(101))
                .andExpect(jsonPath("$.data.entries[0].username").value("20260101"))
                .andExpect(jsonPath("$.data.entries[0].name").value("学生一"))
                .andExpect(jsonPath("$.data.entries[0].cohort").value("front"))
                .andExpect(jsonPath("$.data.entries[0].sortTs").value("2026-12-01T07:00:00Z"))
                .andExpect(jsonPath("$.data.entries[0].joinedAt").value("2026-12-01T07:00:00Z"))
                .andExpect(jsonPath("$.data.entries[1].seq").value(2));

        verify(waitlistAuditService).reconstruct(1L, AT);
    }

    @Test
    void missingAtPassesNullForServiceToDefaultToClock() throws Exception {
        when(waitlistAuditService.reconstruct(any(), any()))
                .thenReturn(new WaitlistOrderView(2L, AT, List.of()));

        mockMvc.perform(get("/api/admin/lectures/2/waitlist-audit")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entries.length()").value(0));

        verify(waitlistAuditService).reconstruct(2L, null);
    }

    @Test
    void nonexistentLectureReturns404() throws Exception {
        when(waitlistAuditService.reconstruct(404L, AT))
                .thenThrow(new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND));

        mockMvc.perform(get("/api/admin/lectures/404/waitlist-audit")
                        .param("at", "2026-12-01T08:00:00Z")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void invalidAtReturns400ValidationError() throws Exception {
        mockMvc.perform(get("/api/admin/lectures/1/waitlist-audit")
                        .param("at", "not-an-instant")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void studentAccessReturns403() throws Exception {
        mockMvc.perform(get("/api/admin/lectures/1/waitlist-audit")
                        .with(SecurityMockMvcRequestPostProcessors.user("20260001").roles("student")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/admin/lectures/1/waitlist-audit"))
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
