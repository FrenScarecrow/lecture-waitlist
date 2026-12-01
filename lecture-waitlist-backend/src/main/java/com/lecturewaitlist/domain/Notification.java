package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * {@code notification} 表实体（2-2 补位通知，写行）。
 * 时间一律 UTC（规则 7）：{@code created_at} 用 {@link Instant} 表达。
 * 站内通知即本库一行数据，必须与产生它的业务变更写在同一事务（ADR-009/规则 10）。
 */
public class Notification {

    private Long id;
    private Long userId;
    private String text;
    private Boolean isRead;
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public Boolean getIsRead() {
        return isRead;
    }

    public void setIsRead(Boolean isRead) {
        this.isRead = isRead;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
