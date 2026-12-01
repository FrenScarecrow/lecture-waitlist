package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.LectureController;
import com.lecturewaitlist.domain.AuditLog;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/lectures/{id}/leave-waitlist HTTP 契约切片测试（2-4）。
 * 覆盖：200 成功（写 leave 审计、无通知、不补位）、404 未候补/讲座不存在、
 * 409 截止后/未开始、401 未认证、403 admin（规则 14）。
 * 规则 19：注入固定 {@link Clock}；时间边界一律 UTC。
 */
@WebMvcTest(LectureController.class)
@Import({SecurityConfig.class, LectureService.class, LeaveWaitlistControllerTest.TestConfig.class})
class LeaveWaitlistControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final long STUDENT_ID = 2L;
    private static final long LECTURE_ID = 7L;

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
    void leaveWaitlistSuccessReturns200AndWritesLeaveAudit() throws Exception {
        when(lectureMapper.lockLectureById(LECTURE_ID))
                .thenReturn(lecture(NOW.minusSeconds(3600), NOW.plusSeconds(3600)));
        when(waitlistMapper.findByLectureAndStudent(LECTURE_ID, STUDENT_ID))
                .thenReturn(waitlistEntry("normal", NOW.minusSeconds(600)));
        when(waitlistMapper.findSeqNumber(LECTURE_ID, STUDENT_ID)).thenReturn(2);
        when(waitlistMapper.deleteByLectureAndStudent(LECTURE_ID, STUDENT_ID)).thenReturn(1);

        mockMvc.perform(post("/api/lectures/7/leave-waitlist").with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("success"));

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogMapper).insert(captor.capture());
        AuditLog saved = captor.getValue();
        assertEquals("leave", saved.getAction());
        assertEquals("user", saved.getActorType());
        assertEquals(STUDENT_ID, saved.getActorId());
        assertEquals(LECTURE_ID, saved.getLectureId());
        assertEquals(2, saved.getSeq());
        assertEquals("normal", saved.getCohort());
        assertEquals(NOW.minusSeconds(600), saved.getSortTs());
        assertEquals(NOW, saved.getCreatedAt());
        assertTrue(saved.getBefore().contains("\"studentId\":" + STUDENT_ID));
        assertTrue(saved.getBefore().contains("\"joinedAt\":\"2026-12-01T07:50:00Z\""));

        // 退出不写通知、不补位、不新增报名。
        verify(notificationMapper, never()).insert(any());
        verify(registrationMapper, never()).insert(any());
        verify(waitlistMapper).deleteByLectureAndStudent(LECTURE_ID, STUDENT_ID);
    }

    @Test
    void leaveWaitlistWithoutEntryReturns404NotFound() throws Exception {
        when(lectureMapper.lockLectureById(LECTURE_ID))
                .thenReturn(lecture(NOW.minusSeconds(3600), NOW.plusSeconds(3600)));
        when(waitlistMapper.findByLectureAndStudent(LECTURE_ID, STUDENT_ID)).thenReturn(null);

        mockMvc.perform(post("/api/lectures/7/leave-waitlist").with(studentAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(waitlistMapper, never()).findSeqNumber(any(), any());
        verify(waitlistMapper, never()).deleteByLectureAndStudent(any(), any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void leaveWaitlistAtDeadlineReturns409RegWindowClosed() throws Exception {
        when(lectureMapper.lockLectureById(LECTURE_ID))
                .thenReturn(lecture(NOW.minusSeconds(3600), NOW));

        mockMvc.perform(post("/api/lectures/7/leave-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(waitlistMapper, never()).findByLectureAndStudent(any(), any());
        verify(waitlistMapper, never()).deleteByLectureAndStudent(any(), any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void leaveWaitlistBeforeOpenReturns409RegWindowClosed() throws Exception {
        when(lectureMapper.lockLectureById(LECTURE_ID))
                .thenReturn(lecture(NOW.plusSeconds(3600), NOW.plusSeconds(7200)));

        mockMvc.perform(post("/api/lectures/7/leave-waitlist").with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));

        verify(waitlistMapper, never()).findByLectureAndStudent(any(), any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void leaveWaitlistNonexistentLectureReturns404NotFound() throws Exception {
        when(lectureMapper.lockLectureById(999L)).thenReturn(null);

        mockMvc.perform(post("/api/lectures/999/leave-waitlist").with(studentAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(waitlistMapper, never()).findByLectureAndStudent(any(), any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void unauthenticatedLeaveWaitlistReturns401Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/leave-waitlist"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    @Test
    void adminLeaveWaitlistReturns403Envelope() throws Exception {
        mockMvc.perform(post("/api/lectures/7/leave-waitlist")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(lectureMapper, never()).lockLectureById(any());
    }

    private Lecture lecture(Instant regOpenAt, Instant regDeadline) {
        Lecture lecture = new Lecture();
        lecture.setId(LECTURE_ID);
        lecture.setTitle("数据库原理");
        lecture.setStartAt(Instant.parse("2026-12-05T08:00:00Z"));
        lecture.setEndAt(Instant.parse("2026-12-05T10:00:00Z"));
        lecture.setCapacity(3);
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(Instant.parse("2026-11-30T09:00:00Z"));
        return lecture;
    }

    private WaitlistEntry waitlistEntry(String cohort, Instant sortTs) {
        WaitlistEntry entry = new WaitlistEntry();
        entry.setId(11L);
        entry.setLectureId(LECTURE_ID);
        entry.setStudentId(STUDENT_ID);
        entry.setCohort(cohort);
        entry.setSortTs(sortTs);
        entry.setJoinedAt(sortTs);
        return entry;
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
