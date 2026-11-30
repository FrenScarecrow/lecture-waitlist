package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 1-2 讲座列表响应 DTO（envelope.data 元素）。
 * 时间一律 UTC（规则 7）；{@code remaining} 由 SQL 派生（{@code capacity − COUNT(registration)}，规则 6），
 * {@code registered} 由 SQL 派生（当前学生是否已报名，1-4 取消报名），
 * {@code waitlisted} 由 SQL 派生（当前学生是否已候补，2-1 加入候补），
 * {@code status} 由 service 读时按 {@code start_at}/{@code end_at} 派生（ADR-011），不落库。
 */
public class LectureListItem {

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
    private Integer remaining;
    private String status;
    private boolean registered;
    private boolean waitlisted;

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

    public Integer getRemaining() {
        return remaining;
    }

    public void setRemaining(Integer remaining) {
        this.remaining = remaining;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isRegistered() {
        return registered;
    }

    public void setRegistered(boolean registered) {
        this.registered = registered;
    }

    public boolean isWaitlisted() {
        return waitlisted;
    }

    public void setWaitlisted(boolean waitlisted) {
        this.waitlisted = waitlisted;
    }
}
