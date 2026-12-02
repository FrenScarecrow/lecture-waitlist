package com.lecturewaitlist.domain;

import java.util.List;

/**
 * 0-3 站内通知列表响应：一次返回未读计数与倒序通知行，避免前端二次请求。
 * {@code unreadCount} 为读时 {@code COUNT(is_read = false)} 派生，不落冗余列（规则 6 精神）。
 */
public record NotificationListView(int unreadCount, List<StudentNotificationView> items) {
}
