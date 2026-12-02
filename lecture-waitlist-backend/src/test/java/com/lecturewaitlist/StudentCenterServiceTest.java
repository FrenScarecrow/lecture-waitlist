package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Notification;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.service.StudentCenterService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.jdbc.Sql;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 0-3 学生个人中心服务层集成测试（真实 mappers + H2 MODE=MySQL）。
 * 覆盖 {@code markRead} 的业务边界：他人/不存在 id 抛 404 且不改变行；本人未读置已读返回减一后的未读数；
 * 重复调用返回相同值（幂等）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:studentcenterservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class StudentCenterServiceTest {

    private static final Instant AT = Instant.parse("2026-12-01T07:00:00Z");

    @Autowired
    private StudentCenterService studentCenterService;

    @Autowired
    private NotificationMapper notificationMapper;

    @Test
    void markReadOfForeignOrMissingNotificationReturns404AndLeavesRowUnread() {
        Long foreign = insertNotification(3L, "他人通知", false);

        BizException foreignEx = assertThrows(BizException.class,
                () -> studentCenterService.markRead(foreign, 2L));
        assertEquals("NOT_FOUND", foreignEx.getCode());
        assertEquals(404, foreignEx.getStatus().value());
        assertFalse(notificationMapper.findByIdAndUserId(foreign, 3L).getIsRead(),
                "归属校验失败时不得改变他人通知的已读态");

        BizException missingEx = assertThrows(BizException.class,
                () -> studentCenterService.markRead(9999L, 2L));
        assertEquals("NOT_FOUND", missingEx.getCode());
        assertEquals(404, missingEx.getStatus().value());
    }

    @Test
    void markReadOfOwnUnreadNotificationReturnsDecrementedUnreadCount() {
        Long unread = insertNotification(2L, "未读通知", false);
        insertNotification(2L, "另一条未读", false);
        assertEquals(2, notificationMapper.countUnreadByUserId(2L));

        assertEquals(1, studentCenterService.markRead(unread, 2L));
        assertTrue(notificationMapper.findByIdAndUserId(unread, 2L).getIsRead());
        assertEquals(1, notificationMapper.countUnreadByUserId(2L));
    }

    @Test
    void repeatedMarkReadReturnsSameUnreadCountAndKeepsRowRead() {
        Long unread = insertNotification(2L, "未读通知", false);

        assertEquals(0, studentCenterService.markRead(unread, 2L));
        assertEquals(0, studentCenterService.markRead(unread, 2L));
        assertTrue(notificationMapper.findByIdAndUserId(unread, 2L).getIsRead());
        assertEquals(0, notificationMapper.countUnreadByUserId(2L));
    }

    private Long insertNotification(Long userId, String text, boolean isRead) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setText(text);
        notification.setIsRead(isRead);
        notification.setCreatedAt(AT);
        notificationMapper.insert(notification);
        return notification.getId();
    }
}
