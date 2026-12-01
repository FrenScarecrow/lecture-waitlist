package com.lecturewaitlist.domain;

import java.time.Instant;

/**
 * 2-5 候补顺序审计的单行结果（读时回放产物，不落库）。
 * {@code seq} 按 {@code (cohort, sort_ts, 行 id)} 读时计算（规则 12/13），与业务排序同口径；
 * {@code username}/{@code name} 来自 {@code user} 表，用户缺失时为 {@code null}；
 * {@code sortTs}/{@code joinedAt} 取被回放的 {@code join} 事件（重新加入视为新生命周期）。
 */
public record WaitlistOrderEntry(
        int seq,
        Long studentId,
        String username,
        String name,
        String cohort,
        Instant sortTs,
        Instant joinedAt) {
}
