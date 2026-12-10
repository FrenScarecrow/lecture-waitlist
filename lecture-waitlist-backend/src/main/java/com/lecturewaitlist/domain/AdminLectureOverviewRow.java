package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 4-1 管理端讲座总览的 MyBatis 结果 bean（{@code findAllWithCounts} 的 {@code resultType}）。
 * 时间一律 UTC（规则 7）；{@code registeredCount}/{@code waitlistedCount} 由 SQL 读时派生（规则 6），不落计数列。
 * 以可变 bean（默认构造 + getter/setter）承接列映射，避免 record 映射问题；
 * <strong>不含 {@code status}</strong>——状态由 service 用注入 {@code Clock} 派生后再构造响应 record。
 */
public class AdminLectureOverviewRow {

    private Long id;
    private String title;
    private Instant startAt;
    private Instant endAt;
    private Integer capacity;
    private Integer registeredCount;
    private Integer waitlistedCount;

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

    public Integer getRegisteredCount() {
        return registeredCount;
    }

    public void setRegisteredCount(Integer registeredCount) {
        this.registeredCount = registeredCount;
    }

    public Integer getWaitlistedCount() {
        return waitlistedCount;
    }

    public void setWaitlistedCount(Integer waitlistedCount) {
        this.waitlistedCount = waitlistedCount;
    }
}
