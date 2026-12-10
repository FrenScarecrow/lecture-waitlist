package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 4-1 管理端讲座总览响应 record（envelope.data 元素）：全部讲座（含已结束）+ 读时计数。
 * 时间一律 UTC（规则 7），前端只做 UTC→Asia/Shanghai 展示；
 * {@code status} 由 service 以注入 {@code Clock} 派生（ADR-011），不落库。
 */
public record AdminLectureOverviewItem(
        Long id,
        String title,
        Instant startAt,
        Instant endAt,
        Integer capacity,
        String status,
        Integer registeredCount,
        Integer waitlistedCount) {
}
