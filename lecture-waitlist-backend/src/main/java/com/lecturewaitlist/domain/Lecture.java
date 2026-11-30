package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * {@code lecture} 表实体（1-1 发布讲座，写行）。
 * 时间一律 UTC（规则 7）：JDBC 存 DATETIME，值用 {@link Instant} 表达。
 * 无 {@code status} 列（ADR-011：状态读时按 start_at/end_at 派生）。
 */
public class Lecture {

    private Long id;
    private String title;
    private Instant startAt;
    private Instant endAt;
    private Integer capacity;
    private Instant regOpenAt;
    private Instant regDeadline;
    private String location;
    private String speaker;
    private String type;
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public void setStartAt(Instant startAt) {
        this.startAt = startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public void setEndAt(Instant endAt) {
        this.endAt = endAt;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public Instant getRegOpenAt() {
        return regOpenAt;
    }

    public void setRegOpenAt(Instant regOpenAt) {
        this.regOpenAt = regOpenAt;
    }

    public Instant getRegDeadline() {
        return regDeadline;
    }

    public void setRegDeadline(Instant regDeadline) {
        this.regDeadline = regDeadline;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getSpeaker() {
        return speaker;
    }

    public void setSpeaker(String speaker) {
        this.speaker = speaker;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
