package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 0-3 学生个人中心站内通知行（读时视图，不落库）。
 * {@code notification} 表无 {@code lecture_id}，通知只展示文本、已读态与时间，不做跳转；
 * 时间一律 UTC（规则 7），展示层转 Asia/Shanghai。
 */
public record StudentNotificationView(
        Long id,
        String text,
        Boolean isRead,
        Instant createdAt) {
}
