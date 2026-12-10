package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
import com.lecturewaitlist.domain.AdminLectureOverviewItem;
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
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/admin/lectures HTTP 契约切片测试（4-1）。
 * 覆盖：200 envelope（含已结束讲座与计数）、空列表 data=[]、403 student、401 未认证（且 Service 未被调用）。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, AdminLectureOverviewControllerTest.TestConfig.class})
class AdminLectureOverviewControllerTest {

    private static final Instant START = Instant.parse("2026-12-05T08:00:00Z");
    private static final Instant END = Instant.parse("2026-12-05T10:00:00Z");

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
    void returnsAllLecturesInEnvelope() throws Exception {
        when(adminLectureOverviewService.list()).thenReturn(List.of(
                new AdminLectureOverviewItem(2L, "已结束讲座",
                        Instant.parse("2026-11-01T08:00:00Z"), Instant.parse("2026-11-01T10:00:00Z"),
                        10, "已结束", 2, 3),
                new AdminLectureOverviewItem(1L, "数据库原理", START, END, 120, "已发布", 0, 0)));

        mockMvc.perform(get("/api/admin/lectures")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(2))
                .andExpect(jsonPath("$.data[0].title").value("已结束讲座"))
                .andExpect(jsonPath("$.data[0].status").value("已结束"))
                .andExpect(jsonPath("$.data[0].registeredCount").value(2))
                .andExpect(jsonPath("$.data[0].waitlistedCount").value(3))
                .andExpect(jsonPath("$.data[1].id").value(1))
                .andExpect(jsonPath("$.data[1].capacity").value(120))
                .andExpect(jsonPath("$.data[1].startAt").value("2026-12-05T08:00:00Z"))
                .andExpect(jsonPath("$.data[1].endAt").value("2026-12-05T10:00:00Z"));
    }

    @Test
    void returnsEmptyArrayWhenNoLectures() throws Exception {
        when(adminLectureOverviewService.list()).thenReturn(List.of());

        mockMvc.perform(get("/api/admin/lectures")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void studentAccessReturns403WithoutCallingService() throws Exception {
        mockMvc.perform(get("/api/admin/lectures")
                        .with(SecurityMockMvcRequestPostProcessors.user("20260001").roles("student")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(adminLectureOverviewService, never()).list();
    }

    @Test
    void unauthenticatedReturns401WithoutCallingService() throws Exception {
        mockMvc.perform(get("/api/admin/lectures"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(adminLectureOverviewService, never()).list();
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
