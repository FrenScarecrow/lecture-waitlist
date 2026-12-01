package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2-2 取消触发补位服务集成测试（真实 mappers + H2 MODE=MySQL，非 Mockito）。
 * 覆盖：有候补补队首（front 优先/同 cohort 按 sort_ts/id）、无候补仅释放名额、未报名 404、窗口外 409、
 * 讲座不存在 404、first_entered_at=被消费候补行 sort_ts、补位通知/审计落库、已候补直报 409 互斥。
 * 规则 3/17：写事务第一条 SQL 为 {@code FOR UPDATE} 锁 lecture 行；规则 19：时间经注入 {@link Clock}。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cancelpromotionservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class CancelPromotionServiceTest {

    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final DateTimeFormatter UTC_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void cancelWithWaitlistPromotesHeadAndWritesNotificationAndAudit() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "front", T2); // front 优先，即使 sort_ts 更晚

        lectureService.cancelRegistration(lectureId, 1L);

        // 报名总数不变：取消 -1，补位 +1。
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(102L, queryLong("SELECT student_id FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals("promoted", queryString("SELECT source FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(T2, ts("SELECT first_entered_at FROM registration WHERE lecture_id = ?", lectureId));

        // 只消费队首：101 仍在候补。
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(101L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));

        // 通知 1 条、文案固定、未读。
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(102L, queryLong("SELECT user_id FROM notification"));
        assertEquals("您已补位成功：《满员讲座》", queryString("SELECT text FROM notification"));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT is_read FROM notification", Integer.class));

        // 通知/审计 created_at 落库且与同一 now 一致（created_at 为秒精度，三者应相等）。
        Instant notificationCreatedAt = ts("SELECT created_at FROM notification");
        assertNotNull(notificationCreatedAt);
        assertEquals(notificationCreatedAt, ts("SELECT created_at FROM audit_log WHERE action = 'cancel'"));
        assertEquals(notificationCreatedAt, ts("SELECT created_at FROM audit_log WHERE action = 'promote'"));

        // 审计：cancel 1 条（user）+ promote 1 条（system）。
        assertEquals(1, auditCount(lectureId, "cancel"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals("user", queryString("SELECT actor_type FROM audit_log WHERE action = 'cancel'"));
        assertEquals(1L, queryLong("SELECT actor_id FROM audit_log WHERE action = 'cancel'"));
        assertEquals("system", queryString("SELECT actor_type FROM audit_log WHERE action = 'promote'"));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT actor_id FROM audit_log WHERE action = 'promote'", Long.class));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT seq FROM audit_log WHERE action = 'promote'", Integer.class));
        assertEquals("front", queryString("SELECT cohort FROM audit_log WHERE action = 'promote'"));
        assertEquals(T2, ts("SELECT sort_ts FROM audit_log WHERE action = 'promote'"));

        // 字段级断言：审计 JSON 字段丢失会被发现（硬删除后 FR-11 靠 before/after 还原）。
        String cancelBefore = queryString("SELECT before FROM audit_log WHERE action = 'cancel'");
        assertTrue(cancelBefore.contains("\"studentId\":1"));
        assertTrue(cancelBefore.contains("\"source\":\"direct\""));
        assertTrue(cancelBefore.contains("\"registeredAt\":\"2026-12-01T07:00:00Z\""));
        assertTrue(cancelBefore.contains("\"firstEnteredAt\":\"2026-12-01T07:00:00Z\""));

        String promoteBefore = queryString("SELECT before FROM audit_log WHERE action = 'promote'");
        assertTrue(promoteBefore.contains("\"studentId\":102"));
        assertTrue(promoteBefore.contains("\"sortTs\":\"2026-12-01T07:10:00Z\""));
        assertTrue(promoteBefore.contains("\"joinedAt\":\"2026-12-01T07:10:00Z\""));

        String promoteAfter = queryString("SELECT after FROM audit_log WHERE action = 'promote'");
        assertTrue(promoteAfter.contains("\"studentId\":102"));
        assertTrue(promoteAfter.contains("\"source\":\"promoted\""));
        assertTrue(promoteAfter.contains("\"firstEnteredAt\":\"2026-12-01T07:10:00Z\""));
    }

    @Test
    void cancelWithoutWaitlistOnlyReleasesSeat() {
        Long lectureId = createLecture(2);
        insertRegistration(lectureId, 1L, T1);

        lectureService.cancelRegistration(lectureId, 1L);

        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, auditCount(lectureId, "cancel"));
        assertEquals(0, auditCount(lectureId, "promote"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void cancelNotRegisteredReturns404AndWritesNoAudit() {
        Long lectureId = createLecture(5);
        insertWaitlist(lectureId, 9L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.cancelRegistration(lectureId, 2L));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
    }

    @Test
    void cancelOutsideWindowReturns409AndDoesNotPromote() {
        Instant now = clock.instant();
        Long lectureId = createLecture(2, now.minus(Duration.ofHours(2)), now.minus(Duration.ofHours(1)));
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.cancelRegistration(lectureId, 1L));

        assertEquals("REG_WINDOW_CLOSED", ex.getCode());
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void cancelNonexistentLectureReturns404() {
        BizException ex = assertThrows(BizException.class,
                () -> lectureService.cancelRegistration(999L, 1L));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void promoteOrdersBySortTsWithinCohort() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 201L, "normal", T2);
        insertWaitlist(lectureId, 202L, "normal", T1); // 更早加入，应排队首

        lectureService.cancelRegistration(lectureId, 1L);

        assertEquals(202L, queryLong("SELECT student_id FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(T1, ts("SELECT first_entered_at FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(201L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));
    }

    @Test
    void promoteBreaksSortTsTiesById() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 201L, "normal", T1); // 同 cohort 同 sort_ts，id 小者优先
        insertWaitlist(lectureId, 202L, "normal", T1);

        lectureService.cancelRegistration(lectureId, 1L);

        assertEquals(201L, queryLong("SELECT student_id FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(T1, ts("SELECT first_entered_at FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(202L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));
    }

    @Test
    void registerWhenAlreadyWaitlistedReturns409DuplicateWaitlist() {
        Long lectureId = createLecture(5);
        insertWaitlist(lectureId, 200L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.register(lectureId, 200L));

        assertEquals("DUPLICATE_WAITLIST", ex.getCode());
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
    }

    @Test
    void registerWhenFullAndAlreadyWaitlistedReturnsDuplicateWaitlistNotFull() {
        // 满员 + 已候补：互斥优先于满员校验，返回 DUPLICATE_WAITLIST 而非 LECTURE_FULL。
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 200L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.register(lectureId, 200L));

        assertEquals("DUPLICATE_WAITLIST", ex.getCode());
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
    }

    @Test
    void promoteOneReturnsTrueWhenHeadPromoted() {
        Long lectureId = createLecture(1);
        insertWaitlist(lectureId, 301L, "normal", T1);
        Lecture lecture = lectureMapper.lockLectureById(lectureId);

        Boolean promoted = new TransactionTemplate(transactionManager)
                .execute(status -> lectureService.promoteOne(lecture, clock.instant()));

        assertEquals(Boolean.TRUE, promoted);
        assertEquals(301L, queryLong("SELECT student_id FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals("promoted", queryString("SELECT source FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, auditCount(lectureId, "promote"));
    }

    @Test
    void promoteOneReturnsFalseWhenNoWaitlist() {
        Long lectureId = createLecture(1);
        Lecture lecture = lectureMapper.lockLectureById(lectureId);

        Boolean promoted = new TransactionTemplate(transactionManager)
                .execute(status -> lectureService.promoteOne(lecture, clock.instant()));

        assertEquals(Boolean.FALSE, promoted);
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    private Long createLecture(int capacity) {
        Instant now = clock.instant();
        return createLecture(capacity, now.minus(Duration.ofHours(1)), now.plus(Duration.ofHours(1)));
    }

    private Long createLecture(int capacity, Instant regOpenAt, Instant regDeadline) {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(now);
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertRegistration(Long lectureId, Long studentId, Instant firstEnteredAt) {
        // JdbcTemplate 绑定 Instant 会按 JVM 默认时区写墙钟，故以 UTC 文本写入，与 UtcInstantTypeHandler 一致。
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
}
