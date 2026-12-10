package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/admin/lectures/{id}/registrations.csv HTTP 契约切片测试（3-2）。
 * 覆盖：BOM 字节与响应头契约、200、404（不写响应体）、403 student、401 未认证。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, RegistrationExportControllerTest.TestConfig.class})
class RegistrationExportControllerTest {

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final String HEADER_LINE = "学号,姓名,状态,报名时间,候补顺序\r\n";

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
    void exportWritesBomAttachmentHeadersAndBody() throws Exception {
        byte[] body = concat(BOM, HEADER_LINE.getBytes(StandardCharsets.UTF_8));
        doAnswer(invocation -> {
            OutputStream out = invocation.getArgument(1);
            out.write(body);
            return null;
        }).when(registrationExportService).writeCsv(eq(1L), any(OutputStream.class));

        mockMvc.perform(get("/api/admin/lectures/1/registrations.csv")
                        .with(user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"lecture-1-registrations.csv\""))
                .andExpect(content().bytes(body));

        verify(registrationExportService).assertLectureExists(1L);
        verify(registrationExportService).writeCsv(eq(1L), any(OutputStream.class));
    }

    @Test
    void writeFailureResetsAttachmentHeadersAndReturns500Json() throws Exception {
        doThrow(new IOException("write failed"))
                .when(registrationExportService).writeCsv(eq(1L), any(OutputStream.class));

        mockMvc.perform(get("/api/admin/lectures/1/registrations.csv")
                        .with(user("admin").roles("admin")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(header().doesNotExist("Content-Disposition"));
    }

    @Test
    void nonexistentLectureReturns404WithoutWritingCsv() throws Exception {
        doThrow(new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND))
                .when(registrationExportService).assertLectureExists(404L);

        mockMvc.perform(get("/api/admin/lectures/404/registrations.csv")
                        .with(user("admin").roles("admin")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(registrationExportService, never()).writeCsv(eq(404L), any(OutputStream.class));
    }

    @Test
    void studentAccessReturns403() throws Exception {
        mockMvc.perform(get("/api/admin/lectures/1/registrations.csv")
                        .with(user("20260001").roles("student")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/admin/lectures/1/registrations.csv"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] result = new byte[first.length + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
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
