package com.lecturewaitlist.config;

import com.lecturewaitlist.common.ApiResponse;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.access.AccessDeniedException;

import java.io.IOException;

/**
 * 规则 14 / ADR-008：统一 Spring Security 鉴权；会话用 Spring Session JDBC 存 MySQL。
 * 学生访问 /api/admin/**、管理员访问学生敏感接口一律 403；未认证访问受保护 /api/** 返回 401 envelope。
 * JSON REST：禁用 CSRF（SameSite=Lax 会话 cookie 兜底），禁用默认 formLogin/httpBasic。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final ObjectMapper objectMapper;

    public SecurityConfig(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/health", "/api/auth/login", "/api/auth/logout").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("admin")
                        .requestMatchers("/api/lectures/*/register").hasRole("student")
                        .requestMatchers("/api/lectures/*/cancel").hasRole("student")
                        .requestMatchers("/api/lectures/*/join-waitlist").hasRole("student")
                        .requestMatchers("/api/lectures/*/leave-waitlist").hasRole("student")
                        .requestMatchers("/api/lectures/*/transfer").hasRole("student")
                        .requestMatchers("/api/student/**").hasRole("student")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(this::writeUnauthorized)
                        .accessDeniedHandler(this::writeForbidden))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED));
        return http.build();
    }

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response,
                                   AuthenticationException ex) throws IOException {
        writeJson(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "未认证或会话已失效");
    }

    private void writeForbidden(HttpServletRequest request, HttpServletResponse response,
                                AccessDeniedException ex) throws IOException {
        writeJson(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "无权访问");
    }

    private void writeJson(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(code, message));
    }
}
