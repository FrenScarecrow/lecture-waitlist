package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.LectureController;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistEntry;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/lectures/{id}/join-waitlist HTTP 契约切片测试（2-1）。
 * 覆盖：200 成功（cohort=normal、sort_ts=joined_at=now、返回顺序号）、409 重复候补/非满员/窗口外、
 * DuplicateKeyException 兜底 409、404 不存在、401 未认证、403 admin。
 * 规则 19：注入固定 {@link Clock}；时间边界一律 UTC。
 */
@WebMvcTest(LectureController.class)
@Import({SecurityConfig.class, LectureService.class, JoinWaitlistControllerTest.TestConfig.class})
class JoinWaitlistControllerTest {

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
    void joinWaitlistSuccessReturns200AndWritesNormalEntry() throws Exception {
        Lecture lecture = fullLecture(3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(3);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(waitlistMapper.findSeqNumber(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.data").value(1));

        ArgumentCaptor<WaitlistEntry> captor = ArgumentCaptor.forClass(WaitlistEntry.class);
        verify(waitlistMapper).insert(captor.capture());
        WaitlistEntry saved = captor.getValue();
        assertEquals(7L, saved.getLectureId());
        assertEquals(STUDENT_ID, saved.getStudentId());
        assertEquals("normal", saved.getCohort());
        assertEquals(NOW, saved.getSortTs());
        assertEquals(NOW, saved.getJoinedAt());
    }

    @Test
    void joinWaitlistReturnsDerivedSeqNumber() throws Exception {
        Lecture lecture = fullLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(5);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(waitlistMapper.findSeqNumber(7L, STUDENT_ID)).thenReturn(3);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(3));
    }

    @Test
    void joinWaitlistAtRegOpenBoundaryReturns200() throws Exception {
        Lecture lecture = lecture(NOW, Instant.parse("2026-12-05T07:30:00Z"), 3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(3);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(waitlistMapper.findSeqNumber(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        verify(waitlistMapper).insert(any());
    }

    @Test
    void joinWaitlistWithNullRegOpenAtReturns200() throws Exception {
        Lecture lecture = lecture(null, Instant.parse("2026-12-05T07:30:00Z"), 3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(3);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(waitlistMapper.findSeqNumber(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        verify(waitlistMapper).insert(any());
    }

    @Test
    void joinWaitlistDuplicateReturns409DuplicateWaitlist() throws Exception {
        Lecture lecture = fullLecture(3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(3);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_WAITLIST"));

        verify(waitlistMapper, never()).insert(any());
        verify(waitlistMapper, never()).findSeqNumber(any(), any());
    }

    @Test
    void joinWaitlistNotFullReturns409LectureNotFull() throws Exception {
        Lecture lecture = fullLecture(5);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(4);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LECTURE_NOT_FULL"));

        verify(waitlistMapper, never()).countByLectureAndStudent(any(), any());
        verify(waitlistMapper, never()).insert(any());
    }

    @Test
    void joinWaitlistAlreadyRegisteredReturns409AlreadyRegistered() throws Exception {
        Lecture lecture = fullLecture(3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REGISTERED"));

        verify(registrationMapper, never()).countByLecture(any());
        verify(waitlistMapper, never()).insert(any());
    }

    @Test
    void joinWaitlistBeforeWindowReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-12-02T08:00:00Z"),
                Instant.parse("2026-12-05T07:30:00Z"),
                3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).countByLecture(any());
        verify(waitlistMapper, never()).countByLectureAndStudent(any(), any());
        verify(waitlistMapper, never()).insert(any());
    }

    @Test
    void joinWaitlistAfterDeadlineReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                Instant.parse("2026-12-01T07:59:59Z"),
                3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(registrationMapper, never()).countByLecture(any());
        verify(waitlistMapper, never()).countByLectureAndStudent(any(), any());
        verify(waitlistMapper, never()).insert(any());
    }

    @Test
    void joinWaitlistDeadlineExactlyAtNowReturns409RegWindowClosed() throws Exception {
        Lecture lecture = lecture(
                Instant.parse("2026-11-30T09:00:00Z"),
                NOW,
                3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));
    }

    @Test
    void joinWaitlistNonexistentLectureReturns404NotFound() throws Exception {
        when(lectureMapper.lockLectureById(999L)).thenReturn(null);

        mockMvc.perform(post("/api/lectures/999/join-waitlist").with(studentAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(waitlistMapper, never()).insert(any());
    }

    @Test
    void duplicateKeyOnInsertReturns409DuplicateWaitlist() throws Exception {
        Lecture lecture = fullLecture(3);
        when(lectureMapper.lockLectureById(7L)).thenReturn(lecture);
        when(registrationMapper.countByLecture(7L)).thenReturn(3);
        when(waitlistMapper.countByLectureAndStudent(7L, STUDENT_ID)).thenReturn(0);
        when(waitlistMapper.insert(any())).thenThrow(new DuplicateKeyException("dup"));

        mockMvc.perform(post("/api/lectures/7/join-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_WAITLIST"));
    }

    @Test
    void unauthenticatedJoinWaitlistReturns401Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/join-waitlist"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    @Test
    void adminJoinWaitlistReturns403Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/join-waitlist")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    private Lecture fullLecture(int capacity) {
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
