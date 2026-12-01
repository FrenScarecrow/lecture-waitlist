package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.LectureController;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/lectures/{id}/cancel 与列表 registered HTTP 契约切片测试（1-4）。
 * 覆盖：200 取消成功（硬删除报名行）、404 未报名/讲座不存在、409 窗口外（开始前/截止后/恰在截止）、
 * 401 未认证、403 admin、列表按当前学生 id 派生并返回 {@code registered}。
 * 规则 19：注入固定 {@link Clock}；时间边界一律 UTC。
 */
@WebMvcTest(LectureController.class)
@Import({SecurityConfig.class, LectureService.class, LectureCancelControllerTest.TestConfig.class})
class LectureCancelControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final long STUDENT_ID = 2L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LectureMapper lectureMapper;

    @MockitoBean
    private RegistrationMapper registrationMapper;

    @MockitoBean
    private WaitlistMapper waitlistMapper;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private NotificationMapper notificationMapper;

    @MockitoBean
    private AuditLogMapper auditLogMapper;

    @Test
    void cancelSuccessReturns200AndDeletesRegistration() throws Exception {
        Lecture lecture = openLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.findByLectureAndStudent(7L, STUDENT_ID)).thenReturn(registration());
        when(registrationMapper.deleteByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("success"));

        verify(registrationMapper).deleteByLectureAndStudent(7L, STUDENT_ID);
    }

    @Test
    void cancelAtRegOpenBoundaryReturns200() throws Exception {
        Lecture lecture = lecture(NOW, Instant.parse("2026-12-05T07:30:00Z"), 5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.findByLectureAndStudent(7L, STUDENT_ID)).thenReturn(registration());
        when(registrationMapper.deleteByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void cancelWithNullRegOpenAtReturns200() throws Exception {
        Lecture lecture = lecture(null, Instant.parse("2026-12-05T07:30:00Z"), 5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.findByLectureAndStudent(7L, STUDENT_ID)).thenReturn(registration());
        when(registrationMapper.deleteByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void cancelNotRegisteredReturns404NotFound() throws Exception {
        Lecture lecture = openLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.deleteByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void cancelNonexistentLectureReturns404NotFound() throws Exception {
        when(lectureMapper.lockLectureById(999L)).thenReturn(null);

        mockMvc.perform(post("/api/lectures/999/cancel").with(studentAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(registrationMapper, never()).deleteByLectureAndStudent(any(), any());
    }

    @Test
    void cancelBeforeWindowReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-12-02T08:00:00Z"),
                Instant.parse("2026-12-05T07:30:00Z"),
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).deleteByLectureAndStudent(any(), any());
    }

    @Test
    void cancelAfterDeadlineReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                Instant.parse("2026-12-01T07:59:59Z"),
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).deleteByLectureAndStudent(any(), any());
    }

    @Test
    void cancelAfterDeadlineReturns409EvenWhenNotRegistered() throws Exception {
        // 取消优先级：窗口校验先于未报名（删 0 行），截止后未报名也应 409 而非 404。
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                Instant.parse("2026-12-01T07:59:59Z"),
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).deleteByLectureAndStudent(any(), any());
    }

    @Test
    void cancelDeadlineExactlyAtNowReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                NOW,
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/cancel").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));
    }

    @Test
    void unauthenticatedCancelReturns401Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/cancel"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    @Test
    void adminCancelReturns403Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/cancel")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    @Test
    void listPassesCurrentStudentIdAndExposesRegistered() throws Exception {
        when(lectureMapper.findNotEndedWithRemaining(NOW, STUDENT_ID)).thenReturn(List.of(listItem(true)));

        mockMvc.perform(get("/api/lectures").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data[0].registered").value(true));

        verify(lectureMapper).findNotEndedWithRemaining(NOW, STUDENT_ID);
    }

    @Test
    void listExposesRegisteredFalseForNonRegisteredStudent() throws Exception {
        when(lectureMapper.findNotEndedWithRemaining(NOW, STUDENT_ID)).thenReturn(List.of(listItem(false)));

        mockMvc.perform(get("/api/lectures").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].registered").value(false));

        verify(lectureMapper).findNotEndedWithRemaining(NOW, STUDENT_ID);
    }

    private Lecture openLecture(int capacity) {
        return lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                Instant.parse("2026-12-05T07:30:00Z"),
                capacity);
    }

    private Lecture lecture(Instant regOpenAt, Instant regDeadline, int capacity) {
        Lecture lecture = new Lecture();
        lecture.setId(7L);
        lecture.setTitle("数据库原理");
        lecture.setStartAt(Instant.parse("2026-12-05T08:00:00Z"));
        lecture.setEndAt(Instant.parse("2026-12-05T10:00:00Z"));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(Instant.parse("2026-11-30T09:00:00Z"));
        return lecture;
    }

    private Registration registration() {
        Registration registration = new Registration();
        registration.setId(1L);
        registration.setLectureId(7L);
        registration.setStudentId(STUDENT_ID);
        registration.setSource("direct");
        registration.setRegisteredAt(NOW);
        registration.setFirstEnteredAt(NOW);
        return registration;
    }

    private LectureListItem listItem(boolean registered) {
        LectureListItem item = new LectureListItem();
        item.setId(7L);
        item.setTitle("数据库原理");
        item.setStartAt(Instant.parse("2026-12-05T08:00:00Z"));
        item.setEndAt(Instant.parse("2026-12-05T10:00:00Z"));
        item.setCapacity(5);
        item.setRegOpenAt(Instant.parse("2026-11-30T09:00:00Z"));
        item.setRegDeadline(Instant.parse("2026-12-05T07:30:00Z"));
        item.setRemaining(4);
        item.setRegistered(registered);
        return item;
    }

    private RequestPostProcessor studentAuth() {
        UserPrincipal principal = new UserPrincipal(STUDENT_ID, "20260001", "hash", "学生一", "student");
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_student")));
        return SecurityMockMvcRequestPostProcessors.authentication(authentication);
    }

    @TestConfiguration
    static class TestConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        UserDetailsService userDetailsService() {
            return username -> {
                if ("20260001".equals(username)) {
                    return new UserPrincipal(STUDENT_ID, "20260001", "hash", "学生一", "student");
                }
                if ("admin".equals(username)) {
                    return new UserPrincipal(1L, "admin", "hash", "助教", "admin");
                }
                throw new UsernameNotFoundException("用户不存在: " + username);
            };
        }
    }
}
