package com.lecturewaitlist;

import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.domain.Lecture;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/admin/lectures HTTP 契约切片测试（1-1）。
 * 覆盖：200 派生 deadline、422 校验（容量/报名开始/结束时间）、403 student、401 未认证。
 * 规则 19：注入固定 {@link Clock}；时间边界一律 UTC。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, LectureService.class, LectureControllerTest.TestConfig.class})
class LectureControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");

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

    @MockitoBean
    private WaitlistAuditService waitlistAuditService;

    @MockitoBean
    private RegistrationExportService registrationExportService;

    @MockitoBean
    private AuditLogQueryService auditLogQueryService;

    @MockitoBean
    private AdminLectureOverviewService adminLectureOverviewService;

    @Test
    void publishLectureReturns200AndDerivesRegDeadline() throws Exception {
        doAnswer(invocation -> {
            Lecture lecture = invocation.getArgument(0);
            lecture.setId(42L);
            return 1;
        }).when(lectureMapper).insert(any());

        String body = """
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120}
                """;

        postAsAdmin(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.id").value(42))
                .andExpect(jsonPath("$.data.title").value("数据库原理"))
                .andExpect(jsonPath("$.data.startAt").value("2026-12-05T00:00:00Z"))
                .andExpect(jsonPath("$.data.endAt").value("2026-12-05T02:00:00Z"))
                .andExpect(jsonPath("$.data.regDeadline").value("2026-12-04T23:30:00Z"))
                .andExpect(jsonPath("$.data.regOpenAt").value("2026-12-01T08:00:00Z"))
                .andExpect(jsonPath("$.data.createdAt").value("2026-12-01T08:00:00Z"));

        ArgumentCaptor<Lecture> captor = ArgumentCaptor.forClass(Lecture.class);
        verify(lectureMapper).insert(captor.capture());
        Lecture saved = captor.getValue();
        assertEquals("数据库原理", saved.getTitle());
        assertEquals(Instant.parse("2026-12-05T00:00:00Z"), saved.getStartAt());
        assertEquals(Instant.parse("2026-12-05T02:00:00Z"), saved.getEndAt());
        assertEquals(120, saved.getCapacity());
        assertEquals(Instant.parse("2026-12-04T23:30:00Z"), saved.getRegDeadline());
        assertEquals(NOW, saved.getCreatedAt());
        assertEquals(NOW, saved.getRegOpenAt());

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogMapper).insert(auditCaptor.capture());
        AuditLog publishAudit = auditCaptor.getValue();
        assertEquals("publish", publishAudit.getAction());
        assertEquals("user", publishAudit.getActorType());
        assertEquals(1L, publishAudit.getActorId());
        assertEquals(42L, publishAudit.getLectureId());
        assertEquals(NOW, publishAudit.getCreatedAt());
        assertNull(publishAudit.getBefore());
        assertTrue(publishAudit.getAfter().contains("\"title\":\"数据库原理\""));
        assertTrue(publishAudit.getAfter().contains("\"capacity\":120"));
    }

    @Test
    void publishLectureWithFutureRegOpenReturns200() throws Exception {
        String body = """
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"regOpenAt":"2026-12-03T08:00:00Z"}
                """;

        mockMvc.perform(post("/api/admin/lectures")
                        .with(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        ArgumentCaptor<Lecture> captor = ArgumentCaptor.forClass(Lecture.class);
        verify(lectureMapper).insert(captor.capture());
        assertEquals(Instant.parse("2026-12-03T08:00:00Z"), captor.getValue().getRegOpenAt());
    }

    @Test
    void capacityNotPositiveReturns422() throws Exception {
        String body = """
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":0}
                """;

        mockMvc.perform(post("/api/admin/lectures")
                        .with(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("容量")));

        verify(lectureMapper, never()).insert(any());
    }

    @Test
    void missingTitleReturns422() throws Exception {
        String body = """
                {"startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120}
                """;

        mockMvc.perform(post("/api/admin/lectures")
                        .with(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("标题")));

        verify(lectureMapper, never()).insert(any());
    }

    @Test
    void regOpenAtBeforeNowReturns422() throws Exception {
        String body = """
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"regOpenAt":"2026-12-01T07:59:59Z"}
                """;

        mockMvc.perform(post("/api/admin/lectures")
                        .with(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("报名开始时间")));

        verify(lectureMapper, never()).insert(any());
    }

    @Test
    void regWindowShorterThan30MinutesReturns422() throws Exception {
        String body = """
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"regOpenAt":"2026-12-04T23:15:00Z"}
                """;

        mockMvc.perform(post("/api/admin/lectures")
                        .with(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("报名开始时间")));

        verify(lectureMapper, never()).insert(any());
    }

    @Test
    void endAtNotAfterStartAtReturns422() throws Exception {
        String body = """
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T00:00:00Z","capacity":120}
                """;

        mockMvc.perform(post("/api/admin/lectures")
                        .with(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("结束时间")));

        verify(lectureMapper, never()).insert(any());
    }

    @Test
    void capacityOneIsAccepted() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":1}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void regOpenAtExactlyAtMinWindowBoundaryIsAccepted() throws Exception {
        // regDeadline = 2026-12-04T23:30:00Z；边界 = regDeadline − 30min = 23:00:00Z
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"regOpenAt":"2026-12-04T23:00:00Z"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void regOpenAtExactlyNowIsAccepted() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"regOpenAt":"2026-12-01T08:00:00Z"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void regOpenAtJustAfterNowIsAccepted() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"regOpenAt":"2026-12-01T08:00:01Z"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void endAtJustAfterStartAtIsAccepted() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T00:00:01Z","capacity":120}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void nullCapacityReturns422() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":null}
                """)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("容量")));
    }

    @Test
    void nullStartAtReturns422() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":null,"endAt":"2026-12-05T02:00:00Z","capacity":120}
                """)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("开始时间")));
    }

    @Test
    void nullEndAtReturns422() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":null,"capacity":120}
                """)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("结束时间")));
    }

    @Test
    void blankOptionalFieldsAreStoredAsNull() throws Exception {
        postAsAdmin("""
                {"title":"数据库原理","startAt":"2026-12-05T00:00:00Z","endAt":"2026-12-05T02:00:00Z","capacity":120,"location":"  ","speaker":"","type":null}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        ArgumentCaptor<Lecture> captor = ArgumentCaptor.forClass(Lecture.class);
        verify(lectureMapper).insert(captor.capture());
        assertNull(captor.getValue().getLocation());
        assertNull(captor.getValue().getSpeaker());
        assertNull(captor.getValue().getType());
    }

    @Test
    void malformedJsonReturns400Envelope() throws Exception {
        postAsAdmin("{not-json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void studentAccessingAdminLecturesReturns403() throws Exception {
        mockMvc.perform(post("/api/admin/lectures")
                        .with(SecurityMockMvcRequestPostProcessors.user("20260001").roles("student"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unauthenticatedAccessingAdminLecturesReturns401() throws Exception {
        mockMvc.perform(post("/api/admin/lectures")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private ResultActions postAsAdmin(String body) throws Exception {
        return mockMvc.perform(post("/api/admin/lectures")
                .with(adminAuth())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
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
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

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
