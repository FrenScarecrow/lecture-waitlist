package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.LectureController;
import com.lecturewaitlist.domain.LectureListItem;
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
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/lectures HTTP 契约切片测试（1-2）。
 * 覆盖：200（remaining/status 派生）、200 已开始状态、200 admin 可访问、401 未认证。
 * 规则 19：注入固定 {@link Clock}；时间边界一律 UTC。
 */
@WebMvcTest(LectureController.class)
@Import({SecurityConfig.class, LectureService.class, LectureListControllerTest.TestConfig.class})
class LectureListControllerTest {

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
    void listReturns200WithDerivedRemainingAndPublishedStatus() throws Exception {
        LectureListItem item = item(
                Instant.parse("2026-12-05T08:00:00Z"),
                Instant.parse("2026-12-05T10:00:00Z"),
                10, 7);
        when(lectureMapper.findNotEndedWithRemaining(any(Instant.class), any(Long.class))).thenReturn(List.of(item));

        mockMvc.perform(get("/api/lectures")
                        .with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].title").value("数据库原理"))
                .andExpect(jsonPath("$.data[0].remaining").value(7))
                .andExpect(jsonPath("$.data[0].status").value("已发布"))
                .andExpect(jsonPath("$.data[0].regOpenAt").value("2026-12-01T00:00:00Z"))
                .andExpect(jsonPath("$.data[0].regDeadline").value("2026-12-05T07:30:00Z"))
                .andExpect(jsonPath("$.data[0].waitlisted").value(false));

        verify(lectureMapper).findNotEndedWithRemaining(NOW, STUDENT_ID);
    }

    @Test
    void listExposesWaitlistedTrueForCurrentStudent() throws Exception {
        LectureListItem item = item(
                Instant.parse("2026-12-05T08:00:00Z"),
                Instant.parse("2026-12-05T10:00:00Z"),
                10, 0);
        item.setWaitlisted(true);
        when(lectureMapper.findNotEndedWithRemaining(any(Instant.class), any(Long.class))).thenReturn(List.of(item));

        mockMvc.perform(get("/api/lectures")
                        .with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].waitlisted").value(true));

        verify(lectureMapper).findNotEndedWithRemaining(NOW, STUDENT_ID);
    }

    @Test
    void listDerivesStartedStatusWhenNowBetweenStartAndEnd() throws Exception {
        LectureListItem item = item(
                Instant.parse("2026-12-01T07:00:00Z"),
                Instant.parse("2026-12-01T10:00:00Z"),
                10, 5);
        when(lectureMapper.findNotEndedWithRemaining(any(Instant.class), any(Long.class))).thenReturn(List.of(item));

        mockMvc.perform(get("/api/lectures")
                        .with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("已开始"));

        verify(lectureMapper).findNotEndedWithRemaining(NOW, STUDENT_ID);
    }

    @Test
    void listDerivesStartedStatusWhenNowEqualsStartAt() throws Exception {
        LectureListItem item = item(
                NOW,
                Instant.parse("2026-12-01T10:00:00Z"),
                10, 5);
        when(lectureMapper.findNotEndedWithRemaining(any(Instant.class), any(Long.class))).thenReturn(List.of(item));

        mockMvc.perform(get("/api/lectures")
                        .with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("已开始"));
    }

    @Test
    void listReturnsEmptyArrayWhenNoLectures() throws Exception {
        when(lectureMapper.findNotEndedWithRemaining(any(Instant.class), any(Long.class))).thenReturn(List.of());

        mockMvc.perform(get("/api/lectures")
                        .with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());

        verify(lectureMapper).findNotEndedWithRemaining(NOW, STUDENT_ID);
    }

    @Test
    void adminCanAccessLectureList() throws Exception {
        when(lectureMapper.findNotEndedWithRemaining(any(Instant.class), any(Long.class))).thenReturn(List.of());

        mockMvc.perform(get("/api/lectures")
                        .with(adminAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        verify(lectureMapper).findNotEndedWithRemaining(NOW, 1L);
    }

    @Test
    void unauthenticatedAccessReturns401Envelope() throws Exception {
        mockMvc.perform(get("/api/lectures"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private RequestPostProcessor studentAuth() {
        UserPrincipal principal = new UserPrincipal(STUDENT_ID, "20260001", "unused", "学生一", "student");
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_student")));
        return SecurityMockMvcRequestPostProcessors.authentication(authentication);
    }

    private RequestPostProcessor adminAuth() {
        UserPrincipal principal = new UserPrincipal(1L, "admin", "unused", "助教", "admin");
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_admin")));
        return SecurityMockMvcRequestPostProcessors.authentication(authentication);
    }

    private LectureListItem item(Instant startAt, Instant endAt, int capacity, int remaining) {
        LectureListItem item = new LectureListItem();
        item.setId(1L);
        item.setTitle("数据库原理");
        item.setStartAt(startAt);
        item.setEndAt(endAt);
        item.setCapacity(capacity);
        item.setRegOpenAt(Instant.parse("2026-12-01T00:00:00Z"));
        item.setRegDeadline(Instant.parse("2026-12-05T07:30:00Z"));
        item.setRemaining(remaining);
        item.setWaitlisted(false);
        return item;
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
                    return new UserPrincipal(2L, "20260001", "unused", "学生一", "student");
                }
                if ("admin".equals(username)) {
                    return new UserPrincipal(1L, "admin", "unused", "助教", "admin");
                }
                throw new UsernameNotFoundException("用户不存在: " + username);
            };
        }
    }
}
