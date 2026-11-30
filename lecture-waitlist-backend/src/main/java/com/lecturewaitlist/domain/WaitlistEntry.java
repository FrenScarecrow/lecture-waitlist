package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * {@code waitlist_entry} 表实体（2-1 加入候补，写行）。
 * 时间一律 UTC（规则 7）：{@code sort_ts}/{@code joined_at} 用 {@link Instant} 表达。
 * {@code cohort} ∈ {front, normal}：正常加入 = {@code normal}，缩容移入（3-1）= {@code front}（ADR-007）。
 * {@code sort_ts} 参与业务排序，{@code joined_at} 仅作审计时间戳（规则 12）。
 * 唯一约束 {@code UNIQUE(lecture_id, student_id)} 是防重复候补最后防线（规则 9）。
 */
public class WaitlistEntry {

    private Long id;
    private Long lectureId;
    private Long studentId;
    private String cohort;
    private Instant sortTs;
    private Instant joinedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLectureId() {
        return lectureId;
    }

    public void setLectureId(Long lectureId) {
        this.lectureId = lectureId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public void setStudentId(Long studentId) {
        this.studentId = studentId;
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

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(Instant joinedAt) {
        this.joinedAt = joinedAt;
    }
}
