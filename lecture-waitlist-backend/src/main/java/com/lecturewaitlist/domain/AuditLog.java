package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * {@code audit_log} 表实体（2-2 取消/补位审计，append-only 写行）。
 * 时间一律 UTC（规则 7）：{@code sort_ts}/{@code created_at} 用 {@link Instant} 表达。
 * 硬删除后无业务行可查，历史只能靠本表还原：{@code action}/{@code seq}/{@code cohort}/{@code sort_ts}/{@code before}/{@code after}。
 * 审计必须与业务变更写在同一事务（规则 10）。
 */
public class AuditLog {

    private Long id;
    private Long actorId;
    private String actorType;
    private Long lectureId;
    private String action;
    private Integer seq;
    private String cohort;
    private Instant sortTs;
    private String before;
    private String after;
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public String getActorType() {
        return actorType;
    }

    public void setActorType(String actorType) {
        this.actorType = actorType;
    }

    public Long getLectureId() {
        return lectureId;
    }

    public void setLectureId(Long lectureId) {
        this.lectureId = lectureId;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public Integer getSeq() {
        return seq;
    }

    public void setSeq(Integer seq) {
        this.seq = seq;
    }

    public String getCohort() {
        return cohort;
    }

    public void setCohort(String cohort) {
        this.cohort = cohort;
    }

    public Instant getSortTs() {
        return sortTs;
    }

    public void setSortTs(Instant sortTs) {
        this.sortTs = sortTs;
    }

    public String getBefore() {
        return before;
    }

    public void setBefore(String before) {
        this.before = before;
    }

    public String getAfter() {
        return after;
    }

    public void setAfter(String after) {
        this.after = after;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
