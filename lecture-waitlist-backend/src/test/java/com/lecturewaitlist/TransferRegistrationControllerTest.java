package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.LectureController;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/lectures/{id}/transfer 契约与鉴权测试。
 * 覆盖：200 成功并透传会话学生 id/学号、受让学号空白 422、业务冲突 409、
 * 未认证 401、admin 403。
 */
@WebMvcTest(LectureController.class)
@Import({SecurityConfig.class, TransferRegistrationControllerTest.SecurityTestConfig.class})
class TransferRegistrationControllerTest {

    private static final long STUDENT_ID = 2L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LectureService lectureService;

    // @SpringBootApplication 上的 @MapperScan 会让切片测试也注册 Mapper 工厂，需以 mock 覆盖。
    @MockitoBean
    private LectureMapper lectureMapper;

    @MockitoBean
    private RegistrationMapper registrationMapper;

    @MockitoBean
    private WaitlistMapper waitlistMapper;

    @MockitoBean
    private NotificationMapper notificationMapper;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private AuditLogMapper auditLogMapper;

    @Test
    void transferSuccessReturns200() throws Exception {
        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUsername\":\"20260002\"}")
                        .with(studentAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("success"));

        verify(lectureService).transferRegistration(7L, STUDENT_ID, "20260002");
    }

    @Test
    void blankTargetUsernameReturns422() throws Exception {
        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUsername\":\"  \"}")
                        .with(studentAuth()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verify(lectureService, never()).transferRegistration(anyLong(), anyLong(), anyString());
    }

    @Test
    void missingTargetUsernameReturns422() throws Exception {
        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(studentAuth()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verify(lectureService, never()).transferRegistration(anyLong(), anyLong(), anyString());
    }

    @Test
    void transferAfterDeadlineReturns409() throws Exception {
        doThrow(new BizException("REG_WINDOW_CLOSED", "报名已截止，无法转让名额", HttpStatus.CONFLICT))
                .when(lectureService).transferRegistration(7L, STUDENT_ID, "20260002");

        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUsername\":\"20260002\"}")
                        .with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REG_WINDOW_CLOSED"));
    }

    @Test
    void transferToRegisteredStudentReturns409() throws Exception {
        doThrow(new BizException("TARGET_ALREADY_REGISTERED", "该同学已报名本讲座", HttpStatus.CONFLICT))
                .when(lectureService).transferRegistration(7L, STUDENT_ID, "20260002");

        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUsername\":\"20260002\"}")
                        .with(studentAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TARGET_ALREADY_REGISTERED"));
    }

    @Test
    void unauthenticatedTransferReturns401() throws Exception {
        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUsername\":\"20260002\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(lectureService, never()).transferRegistration(any(), any(), any());
    }

    @Test
    void adminTransferReturns403() throws Exception {
        mockMvc.perform(post("/api/lectures/7/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUsername\":\"20260002\"}")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(lectureService, never()).transferRegistration(any(), any(), any());
    }

    private RequestPostProcessor studentAuth() {
        UserPrincipal principal = new UserPrincipal(STUDENT_ID, "20260001", "hash", "学生一", "student");
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_student")));
        return SecurityMockMvcRequestPostProcessors.authentication(authentication);
    }

    @TestConfiguration
    static class SecurityTestConfig {

        @Bean
        UserDetailsService userDetailsService() {
            return username -> new UserPrincipal(STUDENT_ID, username, "unused-hash", "学生一", "student");
        }
    }
}
