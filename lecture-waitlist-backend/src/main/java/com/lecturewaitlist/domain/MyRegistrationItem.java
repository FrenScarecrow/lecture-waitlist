package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 0-3 学生个人中心「我的报名」行（读时视图，不落库）。
 * 只暴露展示所需字段，不含 {@code studentId}，避免泄露本人以外信息；
 * 时间一律 UTC（规则 7），展示层转 Asia/Shanghai。
 */
public record MyRegistrationItem(
        Long lectureId,
        String title,
        Instant startAt,
        Instant endAt,
        String location,
        String speaker,
        String type,
        String source,
        Instant registeredAt) {
}
