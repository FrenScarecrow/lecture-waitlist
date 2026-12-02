package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.MyRegistrationItem;
import com.lecturewaitlist.domain.MyWaitlistItem;
import com.lecturewaitlist.domain.Notification;
import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.domain.StudentNotificationView;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 0-3 学生个人中心 Mapper SQL/映射集成测试（H2 MySQL 兼容模式，不连真实 MySQL）。
 * 覆盖：我的报名 join 字段与排序、我的候补 ROW_NUMBER 顺序号口径与讲座 join、
 * 通知倒序与未读计数、归属查询与置已读幂等（id + userId 同时匹配）。
 */
@MybatisTest(properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(StudentCenterMapperTest.DataSourceConfig.class)
@Sql(scripts = "/cancelpromotion-schema.sql")
class StudentCenterMapperTest {

    private static final Instant EARLY_START = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant LATE_START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant AT = Instant.parse("2026-12-01T07:00:00Z");

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private RegistrationMapper registrationMapper;

    @Autowired
    private WaitlistMapper waitlistMapper;

    @Autowired
    private NotificationMapper notificationMapper;

    @Test
    void findByStudentIdJoinsLectureAndOrdersByStartAt() {
        Long late = insertLecture("晚场", LATE_START, LATE_START.plus(Duration.ofHours(2)));
        Long early = insertLecture("早场", EARLY_START, EARLY_START.plus(Duration.ofHours(1)));

        insertRegistration(late, 2L, "direct", AT);
        insertRegistration(early, 2L, "promoted", AT.plusSeconds(60));
        insertRegistration(early, 3L, "direct", AT);

        List<MyRegistrationItem> items = registrationMapper.findByStudentId(2L);

        assertEquals(2, items.size());
        MyRegistrationItem first = items.get(0);
        assertEquals(early, first.lectureId());
        assertEquals("早场", first.title());
        assertEquals(EARLY_START, first.startAt());
        assertEquals(EARLY_START.plus(Duration.ofHours(1)), first.endAt());
        assertEquals("A101", first.location());
        assertEquals("张老师", first.speaker());
        assertEquals("学术", first.type());
        assertEquals("promoted", first.source());
        assertEquals(AT.plusSeconds(60), first.registeredAt());

        assertEquals(late, items.get(1).lectureId());
        assertEquals("direct", items.get(1).source());

        // 只返回本人记录；其他学生不影响结果。
        assertEquals(1, registrationMapper.findByStudentId(3L).size());
        assertTrue(registrationMapper.findByStudentId(999L).isEmpty());
    }

    @Test
    void findByStudentIdComputesSeqWithRowNumberAndJoinsLecture() {
        Long late = insertLecture("晚场", LATE_START, LATE_START.plus(Duration.ofHours(2)));
        Long early = insertLecture("早场", EARLY_START, EARLY_START.plus(Duration.ofHours(1)));

        // 晚场队列：front 优先于 normal，normal 内部按 sort_ts；join 的普通队尾排第 3。
        insertWaitlist(late, 101L, "normal", Instant.parse("2026-12-01T08:03:00Z"));
        insertWaitlist(late, 102L, "front", Instant.parse("2026-12-01T09:00:00Z"));
        insertWaitlist(late, 103L, "normal", Instant.parse("2026-12-01T08:01:00Z"));
        insertWaitlist(early, 101L, "normal", Instant.parse("2026-12-01T08:00:00Z"));

        List<MyWaitlistItem> joinedBoth = waitlistMapper.findByStudentId(101L);

        assertEquals(2, joinedBoth.size());
        assertEquals(early, joinedBoth.get(0).lectureId());
        assertEquals("早场", joinedBoth.get(0).title());
        assertEquals(1, joinedBoth.get(0).seq());
        assertEquals("normal", joinedBoth.get(0).cohort());
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), joinedBoth.get(0).joinedAt());

        assertEquals(late, joinedBoth.get(1).lectureId());
        assertEquals(3, joinedBoth.get(1).seq());
        assertEquals(EARLY_START, joinedBoth.get(0).startAt());

        MyWaitlistItem front = waitlistMapper.findByStudentId(102L).get(0);
        assertEquals(1, front.seq());
        assertEquals("front", front.cohort());
        assertEquals("晚场", front.title());
        assertEquals("A101", front.location());
        assertEquals("张老师", front.speaker());
        assertEquals("学术", front.type());

        assertEquals(2, waitlistMapper.findByStudentId(103L).get(0).seq());
        assertTrue(waitlistMapper.findByStudentId(999L).isEmpty());
    }

    @Test
    void notificationsAreDescendingAndUnreadCountIsDerived() {
        Long readOld = insertNotification(2L, "最早已读", true, Instant.parse("2026-12-01T08:00:00Z"));
        Long unreadOlder = insertNotification(2L, "未读一", false, Instant.parse("2026-12-01T09:00:00Z"));
        Long unreadNewer = insertNotification(2L, "未读二", false, Instant.parse("2026-12-01T09:00:00Z"));
        Long otherUser = insertNotification(3L, "他人通知", false, Instant.parse("2026-12-01T10:00:00Z"));

        List<StudentNotificationView> items = notificationMapper.findByUserId(2L);

        assertEquals(3, items.size());
        // created_at DESC, id DESC：同一时间戳时后插入的排在前面。
        assertEquals(List.of(unreadNewer, unreadOlder, readOld),
                items.stream().map(StudentNotificationView::id).toList());
        assertFalse(items.get(0).isRead());
        assertTrue(items.get(2).isRead());
        assertEquals(2, notificationMapper.countUnreadByUserId(2L));
        assertEquals(0, notificationMapper.countUnreadByUserId(999L));
        assertTrue(notificationMapper.findByUserId(999L).isEmpty());

        assertNotNull(notificationMapper.findByIdAndUserId(unreadOlder, 2L));
        assertNull(notificationMapper.findByIdAndUserId(unreadOlder, 3L));
        assertNull(notificationMapper.findByIdAndUserId(otherUser, 2L));
    }

    @Test
    void markReadMatchesUserAndIsIdempotent() {
        Long unread = insertNotification(2L, "未读通知", false, Instant.parse("2026-12-01T09:00:00Z"));
        Long otherUser = insertNotification(3L, "他人通知", false, Instant.parse("2026-12-01T10:00:00Z"));
        insertNotification(2L, "另一条未读", false, Instant.parse("2026-12-01T09:00:00Z"));

        assertEquals(2, notificationMapper.countUnreadByUserId(2L));

        // 他人通知：id 匹配但 userId 不匹配，影响 0 行且不改变已读态。
        assertEquals(0, notificationMapper.markReadByIdAndUserId(otherUser, 2L));
        assertEquals(2, notificationMapper.countUnreadByUserId(2L));

        // 本人通知：置已读，未读数减一；重复更新幂等，未读数不变。
        assertEquals(1, notificationMapper.markReadByIdAndUserId(unread, 2L));
        assertEquals(1, notificationMapper.countUnreadByUserId(2L));
        assertEquals(1, notificationMapper.markReadByIdAndUserId(unread, 2L));
        assertEquals(1, notificationMapper.countUnreadByUserId(2L));
        assertTrue(notificationMapper.findByIdAndUserId(unread, 2L).getIsRead());
    }

    private Long insertLecture(String title, Instant startAt, Instant endAt) {
        Lecture lecture = new Lecture();
        lecture.setTitle(title);
        lecture.setStartAt(startAt);
        lecture.setEndAt(endAt);
        lecture.setCapacity(1);
        lecture.setRegOpenAt(null);
        lecture.setRegDeadline(startAt.minus(Duration.ofMinutes(30)));
        lecture.setLocation("A101");
        lecture.setSpeaker("张老师");
        lecture.setType("学术");
        lecture.setCreatedAt(AT.minus(Duration.ofHours(1)));
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertRegistration(Long lectureId, Long studentId, String source, Instant registeredAt) {
        Registration registration = new Registration();
        registration.setLectureId(lectureId);
        registration.setStudentId(studentId);
        registration.setSource(source);
        registration.setRegisteredAt(registeredAt);
        registration.setFirstEnteredAt(registeredAt);
        registrationMapper.insert(registration);
    }

    private void insertWaitlist(Long lectureId, Long studentId, String cohort, Instant sortTs) {
        WaitlistEntry entry = new WaitlistEntry();
        entry.setLectureId(lectureId);
        entry.setStudentId(studentId);
        entry.setCohort(cohort);
        entry.setSortTs(sortTs);
        entry.setJoinedAt(sortTs);
        waitlistMapper.insert(entry);
    }

    private Long insertNotification(Long userId, String text, boolean isRead, Instant createdAt) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setText(text);
        notification.setIsRead(isRead);
        notification.setCreatedAt(createdAt);
        notificationMapper.insert(notification);
        return notification.getId();
    }

    @TestConfiguration
    static class DataSourceConfig {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName("org.h2.Driver");
            dataSource.setUrl("jdbc:h2:mem:studentcentermappertest;MODE=MySQL;DB_CLOSE_DELAY=-1");
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
