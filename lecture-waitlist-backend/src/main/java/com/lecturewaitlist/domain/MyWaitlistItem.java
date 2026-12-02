package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 0-3 学生个人中心「我的候补」行（读时视图，不落库）。
 * {@code seq} 由 SQL 以 {@code ROW_NUMBER() OVER (PARTITION BY lecture_id ORDER BY ...)}
 * 读时计算（ADR-007/规则 12），与业务排序口径一致，不落库；
 * 时间一律 UTC（规则 7），展示层转 Asia/Shanghai。
 */
public record MyWaitlistItem(
        Long lectureId,
        String title,
        Instant startAt,
        Instant endAt,
        String location,
        String speaker,
        String type,
        Integer seq,
        String cohort,
        Instant joinedAt) {
}
