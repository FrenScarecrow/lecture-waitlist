package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.config.SecurityConfig;
import com.lecturewaitlist.controller.AdminController;
import com.lecturewaitlist.domain.CurrentUser;
import com.lecturewaitlist.domain.User;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.AuthService;
import com.lecturewaitlist.service.AdminLectureOverviewService;
import com.lecturewaitlist.service.AuditLogQueryService;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.RegistrationExportService;
import com.lecturewaitlist.service.UserDetailsServiceImpl;
import com.lecturewaitlist.service.UserPrincipal;
import com.lecturewaitlist.service.WaitlistAuditService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 0-2 认证与鉴权测试。
 * 单元测试：BCrypt 密码编码、role → ROLE_&lt;role&gt; 映射。
 * 切片测试：未认证 → 401、student 访问 admin 接口 → 403（规则 14）。
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, AuthSecurityTest.SecurityTestConfig.class})
class AuthSecurityTest {

    @Autowired
    private MockMvc mockMvc;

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

    @Test
    void passwordEncoderUsesBCrypt() {
        BCryptPasswordEncoder encoder = new SecurityConfig(new ObjectMapper()).passwordEncoder();
        String hash = encoder.encode("student123");
        assertTrue(hash.startsWith("$2"), "BCrypt 哈希应以 $2 开头");
        assertTrue(encoder.matches("student123", hash), "编码后应能匹配原密码");
        assertFalse(encoder.matches("wrong-password", hash), "错误密码不应匹配");
    }

    @Test
    void roleIsMappedToRolePrefixedAuthority() {
        UserMapper stubMapper = userMapper(username -> switch (username) {
            case "admin" -> user(1L, "admin", "hash", "助教", "admin");
            case "20260001" -> user(2L, "20260001", "hash", "学生一", "student");
            default -> null;
        });
        UserDetailsServiceImpl service = new UserDetailsServiceImpl(stubMapper);

        var admin = service.loadUserByUsername("admin");
        assertTrue(admin.getAuthorities().stream()
                .anyMatch(a -> "ROLE_admin".equals(a.getAuthority())));

        var student = service.loadUserByUsername("20260001");
        assertTrue(student.getAuthorities().stream()
                .anyMatch(a -> "ROLE_student".equals(a.getAuthority())));
        assertTrue(student instanceof UserPrincipal principal && "学生一".equals(principal.name()));
    }

    @Test
    void unknownUsernameThrows() {
        UserMapper stubMapper = userMapper(username -> null);
        UserDetailsServiceImpl service = new UserDetailsServiceImpl(stubMapper);
        assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername("nobody"));
    }

    @Test
    void unauthenticatedApiReturns401() throws Exception {
        mockMvc.perform(get("/api/admin/health"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void studentAccessingAdminApiReturns403() throws Exception {
        mockMvc.perform(get("/api/admin/health")
                        .with(SecurityMockMvcRequestPostProcessors.user("20260001").roles("student")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void adminAccessingAdminApiReturns200() throws Exception {
        mockMvc.perform(get("/api/admin/health")
                        .with(SecurityMockMvcRequestPostProcessors.user("admin").roles("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void loginSuccessReturnsCurrentUserWithStudentRole() {
        AuthenticationManager manager = Mockito.mock(AuthenticationManager.class);
        UserPrincipal principal = new UserPrincipal(2L, "20260001", "hash", "学生一", "student");
        Authentication auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        Mockito.when(manager.authenticate(Mockito.any())).thenReturn(auth);

        AuthService service = new AuthService(manager, "SESSION");
        CurrentUser result = service.login("20260001", "student123",
                new MockHttpServletRequest(), new MockHttpServletResponse());

        assertEquals("20260001", result.username());
        assertEquals("student", result.role());
        assertEquals("学生一", result.name());
    }

    @Test
    void loginSuccessReturnsCurrentUserWithAdminRole() {
        AuthenticationManager manager = Mockito.mock(AuthenticationManager.class);
        UserPrincipal principal = new UserPrincipal(1L, "admin", "hash", "助教", "admin");
        Authentication auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        Mockito.when(manager.authenticate(Mockito.any())).thenReturn(auth);

        AuthService service = new AuthService(manager, "SESSION");
        CurrentUser result = service.login("admin", "admin123",
                new MockHttpServletRequest(), new MockHttpServletResponse());

        assertEquals("admin", result.role());
        assertEquals("助教", result.name());
    }

    @Test
    void loginFailureThrowsUnifiedUnauthorized() {
        AuthenticationManager manager = Mockito.mock(AuthenticationManager.class);
        Mockito.when(manager.authenticate(Mockito.any()))
                .thenThrow(new BadCredentialsException("bad credentials"));

        AuthService service = new AuthService(manager, "SESSION");
        BizException ex = assertThrows(BizException.class, () -> service.login("x", "wrong",
                new MockHttpServletRequest(), new MockHttpServletResponse()));

        assertEquals("UNAUTHORIZED", ex.getCode());
        assertEquals("用户名或密码错误", ex.getMessage());
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatus());
    }

    @Test
    void loginStoresSecurityContextInSession() {
        UserPrincipal principal = new UserPrincipal(2L, "20260001", "hash", "学生一", "student");
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities());
        AuthenticationManager authenticationManager = Mockito.mock(AuthenticationManager.class);
        Mockito.when(authenticationManager.authenticate(any())).thenReturn(authentication);

        AuthService service = new AuthService(authenticationManager, "SESSION");
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        CurrentUser result = service.login("20260001", "student123", request, response);

        assertEquals("20260001", result.username());
        assertEquals("student", result.role());
        MockHttpSession session = (MockHttpSession) request.getSession(false);
        assertNotNull(session);
        Object attribute = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertTrue(attribute instanceof SecurityContext);
        SecurityContext context = (SecurityContext) attribute;
        assertTrue(context.getAuthentication().getPrincipal() instanceof UserPrincipal);
        assertEquals("20260001", ((UserPrincipal) context.getAuthentication().getPrincipal()).username());
    }

    @Test
    void logoutInvalidatesSessionAndClearsCookie() {
        AuthenticationManager authenticationManager = Mockito.mock(AuthenticationManager.class);
        AuthService service = new AuthService(authenticationManager, "SESSION");
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);

        service.logout(request, response);

        assertTrue(session.isInvalid());
        Cookie cookie = response.getCookie("SESSION");
        assertNotNull(cookie);
        assertEquals(0, cookie.getMaxAge());
        assertEquals("/", cookie.getPath());
    }

    private static User user(Long id, String username, String passwordHash, String name, String role) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash(passwordHash);
        user.setName(name);
        user.setRole(role);
        return user;
    }

    private static UserMapper userMapper(Function<String, User> byUsername) {
        return new UserMapper() {
            @Override
            public User findByUsername(String username) {
                return byUsername.apply(username);
            }

            @Override
            public List<User> findByIds(List<Long> ids) {
                return List.of();
            }
        };
    }

    @TestConfiguration
    static class SecurityTestConfig {

        @Bean
        UserDetailsService userDetailsService() {
            return username -> new UserPrincipal(1L, username, "unused-hash", "测试用户", "student");
        }
    }
}
