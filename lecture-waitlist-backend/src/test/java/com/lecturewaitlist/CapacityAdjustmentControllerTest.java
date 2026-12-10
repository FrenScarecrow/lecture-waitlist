package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
import com.lecturewaitlist.domain.ResizeCapacityResult;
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
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PUT /api/admin/lectures/{id}/capacity HTTP 契约切片测试（3-1）。
 * 覆盖：200 envelope（管理员 id 透传）、404、409 窗口外、422 非法/缺失容量、403 student、401 未认证。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, CapacityAdjustmentControllerTest.TestConfig.class})
class CapacityAdjustmentControllerTest {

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
    void resizeReturns200WithCounts() throws Exception {
        when(lectureService.resizeCapacity(1L, 7L, 3))
                .thenReturn(new ResizeCapacityResult(7L, 1, 3, 3, 1, 2, 0));

        mockMvc.perform(put("/api/admin/lectures/7/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capacity\":3}")
                        .with(adminAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.lectureId").value(7))
                .andExpect(jsonPath("$.data.previousCapacity").value(1))
                .andExpect(jsonPath("$.data.capacity").value(3))
                .andExpect(jsonPath("$.data.registeredCount").value(3))
                .andExpect(jsonPath("$.data.waitlistedCount").value(1))
                .andExpect(jsonPath("$.data.promotedCount").value(2))
                .andExpect(jsonPath("$.data.movedCount").value(0));
    }

    @Test
    void nonexistentLectureReturns404() throws Exception {
        when(lectureService.resizeCapacity(any(), any(), anyInt()))
                .thenThrow(new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND));

        mockMvc.perform(put("/api/admin/lectures/404/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capacity\":3}")
                        .with(adminAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void windowClosedReturns409() throws Exception {
        when(lectureService.resizeCapacity(any(), any(), anyInt()))
                .thenThrow(new BizException("CAPACITY_WINDOW_CLOSED", "容量调整已截止（开始前 60 分钟）",
                        HttpStatus.CONFLICT));

        mockMvc.perform(put("/api/admin/lectures/7/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capacity\":3}")
                        .with(adminAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAPACITY_WINDOW_CLOSED"));
    }

    @Test
    void zeroCapacityReturns422() throws Exception {
        mockMvc.perform(put("/api/admin/lectures/7/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capacity\":0}")
                        .with(adminAuth()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verify(lectureService, never()).resizeCapacity(any(), any(), anyInt());
    }

    @Test
    void missingCapacityReturns422() throws Exception {
        mockMvc.perform(put("/api/admin/lectures/7/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(adminAuth()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verify(lectureService, never()).resizeCapacity(any(), any(), anyInt());
    }

    @Test
    void studentAccessReturns403() throws Exception {
        mockMvc.perform(put("/api/admin/lectures/7/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capacity\":3}")
                        .with(SecurityMockMvcRequestPostProcessors.user("20260001").roles("student")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(lectureService, never()).resizeCapacity(any(), any(), anyInt());
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(put("/api/admin/lectures/7/capacity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capacity\":3}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(lectureService, never()).resizeCapacity(any(), any(), anyInt());
    }

    private RequestPostProcessor adminAuth() {
        UserPrincipal principal = new UserPrincipal(1L, "admin", "hash", "助教", "admin");
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_admin")));
        return SecurityMockMvcRequestPostProcessors.authentication(authentication);
    }

    @TestConfiguration
    static class TestConfig {

        @Bean
        UserDetailsService userDetailsService() {
            return username -> {
                if ("admin".equals(username)) {
                    return new UserPrincipal(1L, "admin", "hash", "助教", "admin");
                }
                throw new UsernameNotFoundException("用户不存在: " + username);
            };
        }
    }
}
