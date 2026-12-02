package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.StudentCenterController;
import com.lecturewaitlist.domain.MyRegistrationItem;
import com.lecturewaitlist.domain.MyWaitlistItem;
import com.lecturewaitlist.domain.NotificationListView;
import com.lecturewaitlist.domain.StudentNotificationView;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.StudentCenterService;
import com.lecturewaitlist.service.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 0-3 /api/student/** HTTP 契约与权限切片测试。
 * 覆盖：student 200 契约、admin 403、匿名 401、标记他人/不存在通知 404、重复点击幂等。
 */
@WebMvcTest(StudentCenterController.class)
@Import({SecurityConfig.class, StudentCenterControllerTest.TestConfig.class})
class StudentCenterControllerTest {

    private static final Instant START = Instant.parse("2026-12-01T08:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant AT = Instant.parse("2026-12-01T07:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StudentCenterService studentCenterService;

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
    void registrationsReturnOnlyCurrentStudentsItemsInEnvelope() throws Exception {
        when(studentCenterService.registrations(2L)).thenReturn(List.of(
                new MyRegistrationItem(1L, "讲座A", START, END, "A101", "张老师", "学术", "direct", AT)));

        mockMvc.perform(get("/api/student/registrations").with(user(student())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].lectureId").value(1))
                .andExpect(jsonPath("$.data[0].title").value("讲座A"))
                .andExpect(jsonPath("$.data[0].startAt").value("2026-12-01T08:00:00Z"))
                .andExpect(jsonPath("$.data[0].endAt").value("2026-12-01T10:00:00Z"))
                .andExpect(jsonPath("$.data[0].source").value("direct"))
                .andExpect(jsonPath("$.data[0].registeredAt").value("2026-12-01T07:00:00Z"));

        verify(studentCenterService).registrations(2L);
    }

    @Test
    void waitlistReturnsSeqInEnvelope() throws Exception {
        when(studentCenterService.waitlist(2L)).thenReturn(List.of(
                new MyWaitlistItem(1L, "讲座A", START, END, "A101", "张老师", "学术",
                        1, "front", AT)));

        mockMvc.perform(get("/api/student/waitlist").with(user(student())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data[0].lectureId").value(1))
                .andExpect(jsonPath("$.data[0].seq").value(1))
                .andExpect(jsonPath("$.data[0].cohort").value("front"))
                .andExpect(jsonPath("$.data[0].joinedAt").value("2026-12-01T07:00:00Z"));

        verify(studentCenterService).waitlist(2L);
    }

    @Test
    void notificationsReturnUnreadCountAndItems() throws Exception {
        when(studentCenterService.notifications(2L)).thenReturn(new NotificationListView(1, List.of(
                new StudentNotificationView(10L, "您已补位成功", false, START),
                new StudentNotificationView(9L, "候补已清空", true, AT))));

        mockMvc.perform(get("/api/student/notifications").with(user(student())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.unreadCount").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].id").value(10))
                .andExpect(jsonPath("$.data.items[0].isRead").value(false))
                .andExpect(jsonPath("$.data.items[1].isRead").value(true));

        verify(studentCenterService).notifications(2L);
    }

    @Test
    void markReadReturnsLatestUnreadCount() throws Exception {
        when(studentCenterService.markRead(10L, 2L)).thenReturn(0);

        mockMvc.perform(post("/api/student/notifications/10/read").with(user(student())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data").value(0));

        verify(studentCenterService).markRead(10L, 2L);
    }

    @Test
    void markReadIsIdempotentForAlreadyReadNotification() throws Exception {
        when(studentCenterService.markRead(9L, 2L)).thenReturn(1);

        mockMvc.perform(post("/api/student/notifications/9/read").with(user(student())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data").value(1));
    }

    @Test
    void markReadOfForeignOrMissingNotificationReturns404() throws Exception {
        when(studentCenterService.markRead(404L, 2L))
                .thenThrow(new BizException("NOT_FOUND", "通知不存在", HttpStatus.NOT_FOUND));

        mockMvc.perform(post("/api/student/notifications/404/read").with(user(student())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void adminAccessReturns403() throws Exception {
        mockMvc.perform(get("/api/student/notifications").with(user(admin())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(studentCenterService);
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/student/registrations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoInteractions(studentCenterService);
    }

    private static UserPrincipal student() {
        return new UserPrincipal(2L, "20260001", "unused", "学生一", "student");
    }

    private static UserPrincipal admin() {
        return new UserPrincipal(1L, "admin", "unused", "助教", "admin");
    }

    @TestConfiguration
    static class TestConfig {

        @Bean
        UserDetailsService userDetailsService() {
            return username -> {
                if ("20260001".equals(username)) {
                    return student();
                }
                throw new UsernameNotFoundException("用户不存在: " + username);
            };
        }
    }
}
