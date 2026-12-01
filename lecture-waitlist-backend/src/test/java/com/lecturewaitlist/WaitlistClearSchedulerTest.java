package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.Notification;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.service.WaitlistClearScheduler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 2-4 截止清空调度集成测试（真实 mappers + H2 MODE=MySQL）。
 * 固定 {@link Clock} = 截止后 61 秒；直接调用调度方法，不受真实 60s 墙钟影响（规则 16/19）。
 * 覆盖：到期两场逐行清空 + 通知 + clear 审计、未到期不动、重复轮次幂等、脏行不发通知、
 * 21 场到期分两轮（首轮 20、次轮 1）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:waitlistclearscheduler;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
@Import(WaitlistClearSchedulerTest.FixedClockConfig.class)
class WaitlistClearSchedulerTest {

    /** 固定时钟 = reg_deadline + 61s（见 {@link #EXPIRED_DEADLINE}）。 */
    private static final Instant NOW = Instant.parse("2026-12-01T08:01:01Z");
    private static final Instant EXPIRED_DEADLINE = NOW.minusSeconds(61);
    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final DateTimeFormatter UTC_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    @Autowired
    private WaitlistClearScheduler scheduler;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @MockitoSpyBean
    private NotificationMapper notificationMapper;

    @Test
    void schedulerClearsExpiredLecturesWithNotificationsAndAuditsButSkipsUnexpired() {
        Long expiredA = createLecture("过期A", EXPIRED_DEADLINE);
        Long expiredB = createLecture("过期B", EXPIRED_DEADLINE);
        Long unexpired = createLecture("未到期", NOW.plus(Duration.ofHours(1)));
        insertWaitlist(expiredA, 101L, "normal", T2); // normal 较晚
        insertWaitlist(expiredA, 102L, "front", T1);  // front 排序最前（seq = 1）
        insertWaitlist(expiredB, 201L, "normal", T1);
        insertWaitlist(unexpired, 301L, "normal", T1);
        assertEquals(NOW, clock.instant(), "测试必须使用固定 Clock");

        scheduler.clearExpiredWaitlists();

        // 到期两场清空，未到期不动。
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", expiredA));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", expiredB));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", unexpired));

        // 每个被清空学生 1 条通知，未到期学生收不到。
        assertEquals(3, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 301L));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ? AND text = ?",
                101L, "候补已清空：《过期A》（未入选）"));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ? AND text = ?",
                201L, "候补已清空：《过期B》（未入选）"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification WHERE is_read = 1"));
        assertEquals(NOW, ts("SELECT created_at FROM notification WHERE user_id = ?", 101L));

        // clear 审计：逐行一条，actor=system/null，seq 按删除前队列顺序，cohort/sort_ts/before 完整。
        assertEquals(2, auditCount(expiredA, "clear"));
        assertEquals(1, auditCount(expiredB, "clear"));
        assertEquals(0, auditCount(unexpired, "clear"));
        assertEquals("system", queryString("SELECT actor_type FROM audit_log WHERE action = 'clear' LIMIT 1"));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT actor_id FROM audit_log WHERE action = 'clear' LIMIT 1", Long.class));
        assertEquals(1, queryInt(
                "SELECT seq FROM audit_log WHERE action = 'clear' AND lecture_id = ? AND cohort = 'front'",
                expiredA));
        assertEquals(2, queryInt(
                "SELECT seq FROM audit_log WHERE action = 'clear' AND lecture_id = ? AND cohort = 'normal'",
                expiredA));
        assertEquals(T1, ts("SELECT sort_ts FROM audit_log WHERE action = 'clear' AND lecture_id = ? AND cohort = 'front'",
                expiredA));
        assertEquals(NOW, ts("SELECT created_at FROM audit_log WHERE action = 'clear' AND lecture_id = ? LIMIT 1", expiredA));

        String before = queryString(
                "SELECT before FROM audit_log WHERE action = 'clear' AND lecture_id = ? AND cohort = 'front'", expiredA);
        assertTrue(before.contains("\"studentId\":102"));
        assertTrue(before.contains("\"sortTs\":\"2026-12-01T07:00:00Z\""));
        assertTrue(before.contains("\"joinedAt\":\"2026-12-01T07:00:00Z\""));
    }

    @Test
    void repeatedRunOnClearedLectureIsIdempotent() {
        Long lectureId = createLecture("过期", EXPIRED_DEADLINE);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);

        scheduler.clearExpiredWaitlists();
        scheduler.clearExpiredWaitlists();

        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(2, count("SELECT COUNT(*) FROM notification"));
        assertEquals(2, auditCount(lectureId, "clear"));
    }

    @Test
    void dirtyWaitlistRowIsDeletedAndAuditedButNotNotified() {
        // 历史脏行：学生同时已报名且仍在候补。仍删行、写审计，但不发「未入选」通知。
        Long lectureId = createLecture("过期脏行", EXPIRED_DEADLINE);
        insertRegistration(lectureId, 101L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);

        scheduler.clearExpiredWaitlists();

        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 101L));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 102L));
        assertEquals(2, auditCount(lectureId, "clear"));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_log WHERE action = 'clear' AND before LIKE ?",
                "%\"studentId\":101%"));
        // 报名行不受清空影响。
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
    }

    @Test
    void clearsAtMostTwentyLecturesPerRun() {
        List<Long> lectureIds = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            Long lectureId = createLecture("过期" + i, EXPIRED_DEADLINE);
            insertWaitlist(lectureId, 1000L + i, "normal", T1);
            lectureIds.add(lectureId);
        }

        scheduler.clearExpiredWaitlists();

        // 首轮清 20 场，剩 1 场（ORDER BY reg_deadline, id 推进）。
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry"));
        assertEquals(20, count("SELECT COUNT(*) FROM notification"));
        assertEquals(20, count("SELECT COUNT(*) FROM audit_log WHERE action = 'clear'"));
        assertEquals(lectureIds.get(20), queryLong("SELECT lecture_id FROM waitlist_entry"));

        scheduler.clearExpiredWaitlists();

        // 次轮清第 21 场。
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry"));
        assertEquals(21, count("SELECT COUNT(*) FROM notification"));
        assertEquals(21, count("SELECT COUNT(*) FROM audit_log WHERE action = 'clear'"));
    }

    @Test
    void doesNothingWhenNoLectureHasExpired() {
        Long lectureId = createLecture("未到期", NOW.plus(Duration.ofHours(1)));
        insertWaitlist(lectureId, 101L, "normal", T1);

        scheduler.clearExpiredWaitlists();

        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void singleLectureFailureRollsBackThatLectureButOtherLecturesContinue() throws Exception {
        // 两场到期讲座：第一场某学生通知写入失败，第二场必须仍被清空。
        Long failing = createLecture("失败场", EXPIRED_DEADLINE);
        Long succeeding = createLecture("成功场", EXPIRED_DEADLINE);
        insertWaitlist(failing, 101L, "normal", T1);
        insertWaitlist(failing, 102L, "normal", T2);
        insertWaitlist(succeeding, 201L, "normal", T1);
        insertWaitlist(succeeding, 202L, "normal", T2);

        doAnswer(invocation -> {
            Notification notification = invocation.getArgument(0);
            if (notification.getUserId() == 101L) {
                throw new IllegalStateException("通知写入失败");
            }
            return 1;
        }).when(notificationMapper).insert(any());

        scheduler.clearExpiredWaitlists();

        // 第一场整体回滚：候补行仍在、无 clear 审计。
        assertEquals(2, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", failing));
        assertEquals(0, auditCount(failing, "clear"));

        // 第二场不受影响：清空并写审计；通知只尝试到 101（失败即中止第一场）、201、202。
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", succeeding));
        assertEquals(2, auditCount(succeeding, "clear"));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationMapper, times(3)).insert(captor.capture());
        assertEquals(List.of(101L, 201L, 202L), captor.getAllValues().stream()
                .map(Notification::getUserId).sorted().toList(),
                "第一场在 101 失败后中止（102 不发通知），第二场 201/202 正常发通知");
    }

    private Long createLecture(String title, Instant regDeadline) {
        Lecture lecture = new Lecture();
        lecture.setTitle(title);
        lecture.setStartAt(NOW.plus(Duration.ofHours(4)));
        lecture.setEndAt(NOW.plus(Duration.ofHours(6)));
        lecture.setCapacity(3);
        lecture.setRegOpenAt(NOW.minus(Duration.ofHours(2)));
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(3)));
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertRegistration(Long lectureId, Long studentId, Instant firstEnteredAt) {
        String utc = UTC_TEXT.format(firstEnteredAt);
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private void insertWaitlist(Long lectureId, Long studentId, String cohort, Instant sortTs) {
        String utc = UTC_TEXT.format(sortTs);
        jdbcTemplate.update("INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, ?, ?, ?)",
                lectureId, studentId, cohort, utc, utc);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int auditCount(Long lectureId, String action) {
        return count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ? AND action = ?", lectureId, action);
    }

    private int queryInt(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        assertNotNull(value);
        return value;
    }

    private Long queryLong(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Long.class, args);
    }

    private String queryString(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private Instant ts(String sql, Object... args) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        return jdbcTemplate.queryForObject(sql, (rs, rowNum) -> {
            Timestamp timestamp = rs.getTimestamp(1, utc);
            return timestamp == null ? null : timestamp.toInstant();
        }, args);
    }

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
