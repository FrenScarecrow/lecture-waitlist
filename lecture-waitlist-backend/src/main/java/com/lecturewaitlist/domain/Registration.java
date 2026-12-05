package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * {@code registration} 表实体（1-3 报名，写行）。
 * 时间一律 UTC（规则 7）：{@code registered_at}/{@code first_entered_at} 用 {@link Instant} 表达。
 * {@code source} ∈ {direct, promoted, transfer}：直接报名 = {@code direct}，补位 = {@code promoted}（ADR-004），
 * 名额转让 = {@code transfer}。
 * 唯一约束 {@code UNIQUE(lecture_id, student_id)} 是防双占最后防线（规则 9）。
 */
public class Registration {

    private Long id;
    private Long lectureId;
    private Long studentId;
    private String source;
    private Instant registeredAt;
    private Instant firstEnteredAt;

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

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Instant getRegisteredAt() {
        return registeredAt;
    }

    public void setRegisteredAt(Instant registeredAt) {
        this.registeredAt = registeredAt;
    }

    public Instant getFirstEnteredAt() {
        return firstEnteredAt;
    }

    public void setFirstEnteredAt(Instant firstEnteredAt) {
        this.firstEnteredAt = firstEnteredAt;
    }
}
