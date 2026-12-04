package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.LectureController;
import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.domain.Lecture;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/lectures/{id}/register HTTP 契约切片测试（1-3）。
 * 覆盖：200 成功（source=direct、first_entered_at=registered_at=now）、409 满员/重复/窗口外、
 * DuplicateKeyException 兜底 409、404 不存在、401 未认证、403 admin。
 * 规则 19：注入固定 {@link Clock}；时间边界一律 UTC。
 */
@WebMvcTest(LectureController.class)
@Import({SecurityConfig.class, LectureService.class, LectureRegisterControllerTest.TestConfig.class})
class LectureRegisterControllerTest {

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
    void registerSuccessReturns200AndWritesDirectRegistration() throws Exception {
        Lecture lecture = openLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(registrationMapper.countByLecture(7L)).thenReturn(0);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("success"));

        ArgumentCaptor<Registration> captor = ArgumentCaptor.forClass(Registration.class);
        verify(registrationMapper).insert(captor.capture());
        Registration saved = captor.getValue();
        assertEquals(7L, saved.getLectureId());
        assertEquals(STUDENT_ID, saved.getStudentId());
        assertEquals("direct", saved.getSource());
        assertEquals(NOW, saved.getRegisteredAt());
        assertEquals(NOW, saved.getFirstEnteredAt());

        // 3-3 报名留痕：与 registration 同事务写入 register 审计（actor=学生，after=报名行快照）。
        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogMapper).insert(auditCaptor.capture());
        AuditLog registerAudit = auditCaptor.getValue();
        assertEquals("register", registerAudit.getAction());
        assertEquals("user", registerAudit.getActorType());
        assertEquals(STUDENT_ID, registerAudit.getActorId());
        assertEquals(7L, registerAudit.getLectureId());
        assertEquals(NOW, registerAudit.getCreatedAt());
        assertNull(registerAudit.getBefore());
        assertTrue(registerAudit.getAfter().contains("\"studentId\":2"));
        assertTrue(registerAudit.getAfter().contains("\"source\":\"direct\""));
    }

    @Test
    void registerAtRegOpenBoundaryReturns200() throws Exception {
        Lecture lecture = lecture(NOW, Instant.parse("2026-12-05T07:30:00Z"), 5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(registrationMapper.countByLecture(7L)).thenReturn(0);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        verify(registrationMapper).insert(any());
    }

    @Test
    void registerWithNullRegOpenAtReturns200() throws Exception {
        Lecture lecture = lecture(null, Instant.parse("2026-12-05T07:30:00Z"), 5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(registrationMapper.countByLecture(7L)).thenReturn(0);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        verify(registrationMapper).insert(any());
    }

    @Test
    void registerFullReturns409LectureFull() throws Exception {
        Lecture lecture = openLecture(3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(registrationMapper.countByLecture(7L)).thenReturn(3);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LECTURE_FULL"));

        verify(registrationMapper, never()).insert(any());
    }

    @Test
    void registerDuplicateReturns409AlreadyRegistered() throws Exception {
        Lecture lecture = openLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REGISTERED"));

        verify(registrationMapper, never()).insert(any());
        verify(registrationMapper, never()).countByLecture(any());
    }

    @Test
    void registerWhenAlreadyWaitlistedReturns409DuplicateWaitlist() throws Exception {
        Lecture lecture = openLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_WAITLIST"));

        verify(registrationMapper, never()).countByLecture(any());
        verify(registrationMapper, never()).insert(any());
    }

    @Test
    void registerBeforeWindowReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-12-02T08:00:00Z"),
                Instant.parse("2026-12-05T07:30:00Z"),
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).countByLectureAndStudent(any(), any());
        verify(registrationMapper, never()).countByLecture(any());
        verify(registrationMapper, never()).insert(any());
    }

    @Test
    void registerAfterDeadlineReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                Instant.parse("2026-12-01T07:59:59Z"),
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).countByLectureAndStudent(any(), any());
        verify(registrationMapper, never()).countByLecture(any());
        verify(registrationMapper, never()).insert(any());
    }

    @Test
    void registerDeadlineExactlyAtNowReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                NOW,
                5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));
    }

    @Test
    void registerNonexistentLectureReturns404NotFound() throws Exception {
        when(lectureMapper.lockLectureById(999L)).thenReturn(null);

        mockMvc.perform(post("/api/lectures/999/register").with(studentAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(registrationMapper, never()).insert(any());
    }

    @Test
    void duplicateKeyOnInsertReturns409AlreadyRegistered() throws Exception {
        Lecture lecture = openLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(registrationMapper.countByLecture(7L)).thenReturn(0);
        when(registrationMapper.insert(any())).thenThrow(new DuplicateKeyException("dup"));

        mockMvc.perform(post("/api/lectures/7/register").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REGISTERED"));
    }

    @Test
    void unauthenticatedRegisterReturns401Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/register"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    @Test
    void adminRegisterReturns403Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/register")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(lectureMapper, never()).lockLectureById(any());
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
