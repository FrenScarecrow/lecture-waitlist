package com.lecturewaitlist.domain;

/**
 * 登录/会话返回给前端的当前用户信息（envelope.data）。
 */
public record CurrentUser(String username, String name, String role) {
}
