package com.lecturewaitlist.domain;

import java.util.List;

/**
 * 3-3 关键操作日志游标分页响应：{@code items} 按 {@code id} 倒序；
 * {@code nextCursor} 为本页条数等于 {@code limit} 时的最后一条 id，否则为 {@code null}（末页）。
 */
public record AuditLogPage(List<AuditLogView> items, Long nextCursor) {
}
