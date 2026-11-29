package com.lecturewaitlist.domain;

/**
 * `user` 表实体（0-2 只读，用于登录加载）。
 * 角色仅来自 {@code role} 单列（student | admin），规则 14：禁止用用户名前缀猜角色。
 */
public class User {

    private Long id;
    private String username;
    private String passwordHash;
    private String name;
    private String role;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }
}
