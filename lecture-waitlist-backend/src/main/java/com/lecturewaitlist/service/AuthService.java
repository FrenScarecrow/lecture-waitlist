package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.CurrentUser;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * JSON 登录/登出/当前用户（ADR-008）。
 * 登录成功显式把 SecurityContext 存入 Spring Session JDBC（HttpSession → MySQL）。
 * 登录失败不区分「账号不存在」与「密码错误」，统一「用户名或密码错误」。
 */
@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();
    private final String sessionCookieName;

    public AuthService(AuthenticationManager authenticationManager,
                       @Value("${server.servlet.session.cookie.name:SESSION}") String sessionCookieName) {
        this.authenticationManager = authenticationManager;
        this.sessionCookieName = sessionCookieName;
    }

    public CurrentUser login(String username, String password,
                             HttpServletRequest request, HttpServletResponse response) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, password));
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, request, response);
            // 会话固定防护：认证成功后轮换 session id（saveContext 已确保 session 存在）
            request.changeSessionId();
            return toCurrentUser(authentication);
        } catch (AuthenticationException ex) {
            throw new BizException("UNAUTHORIZED", "用户名或密码错误", HttpStatus.UNAUTHORIZED);
        }
    }

    public CurrentUser currentUser(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            throw new BizException("UNAUTHORIZED", "未认证或会话已失效", HttpStatus.UNAUTHORIZED);
        }
        return new CurrentUser(principal.username(), principal.name(), principal.role());
    }

    public void logout(HttpServletRequest request, HttpServletResponse response) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        Cookie cookie = new Cookie(sessionCookieName, null);
        cookie.setPath("/");
        cookie.setMaxAge(0);
        cookie.setHttpOnly(true);
        response.addCookie(cookie);
    }

    private CurrentUser toCurrentUser(Authentication authentication) {
        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        return new CurrentUser(principal.username(), principal.name(), principal.role());
    }
}
