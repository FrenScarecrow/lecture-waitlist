package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 3-3 关键操作日志列表行（只读）：{@code audit_log} 行 + 左连接补齐的讲座标题与操作人（学号/姓名）。
 * 用户或讲座缺失、或 {@code actor_type='system'} 时操作人字段为 {@code null}，由前端展示为「系统」。
 * 时间一律 UTC（规则 7），展示层再转 Asia/Shanghai。
 */
public record AuditLogView(
        Long id,
        Instant createdAt,
        Long actorId,
        String actorType,
        String actorUsername,
        String actorName,
        Long lectureId,
        String lectureTitle,
        String action,
        Integer seq,
        String cohort,
        Instant sortTs,
        String before,
        String after) {
}
