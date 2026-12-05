package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.ObjectMapper;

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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 2-4 退出候补服务集成测试（主体为真实 mappers + H2 MODE=MySQL；删除影响 0 行分支用 Mockito mock）。
 * 覆盖：窗口内已候补 → 删行 + 写 leave 审计（seq/cohort/sort_ts/before）、无通知、报名数不变、不触发补位；
 * reg_open_at 为 NULL 时窗口内可退出；脏行（同时已报名+已候补）只删候补行、不动报名；
 * 未候补/讲座不存在/删除影响 0 行 → 404 且不写行；截止时刻起/未开始 → 409 且不删不写。
 * 规则 3/17：写事务第一条 SQL 为 {@code FOR UPDATE} 锁 lecture 行；规则 19：固定 {@link Clock}。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:leavewaitlistservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
@Import(LeaveWaitlistServiceTest.FixedClockConfig.class)
class LeaveWaitlistServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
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

    @Test
    void leaveWaitlistDeletesRowWritesLeaveAuditAndDoesNotPromote() {
        Long lectureId = createLecture(1, NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)));
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);
        assertEquals(NOW, clock.instant(), "测试必须使用固定 Clock");

        lectureService.leaveWaitlist(lectureId, 102L);

        // 只删退出者自己的候补行；队列前移，但不产生空位、不触发补位。
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(101L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1L, queryLong("SELECT student_id FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals("direct", queryString("SELECT source FROM registration WHERE lecture_id = ?", lectureId));

        // 退出不写通知，也不写 promote 审计。
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, auditCount(lectureId, "promote"));

        // leave 审计：actor=退出学生、seq=删除前顺序号（102 排第 2）、cohort/sort_ts=被删行、before=整行快照。
        assertEquals(1, auditCount(lectureId, "leave"));
        assertEquals("user", queryString("SELECT actor_type FROM audit_log WHERE action = 'leave'"));
        assertEquals(102L, queryLong("SELECT actor_id FROM audit_log WHERE action = 'leave'"));
        assertEquals(2, queryInt("SELECT seq FROM audit_log WHERE action = 'leave'"));
        assertEquals("normal", queryString("SELECT cohort FROM audit_log WHERE action = 'leave'"));
        assertEquals(T2, ts("SELECT sort_ts FROM audit_log WHERE action = 'leave'"));
        assertEquals(NOW, ts("SELECT created_at FROM audit_log WHERE action = 'leave'"));

        String before = queryString("SELECT before FROM audit_log WHERE action = 'leave'");
        assertTrue(before.contains("\"studentId\":102"));
        assertTrue(before.contains("\"cohort\":\"normal\""));
        assertTrue(before.contains("\"sortTs\":\"2026-12-01T07:10:00Z\""));
        assertTrue(before.contains("\"joinedAt\":\"2026-12-01T07:10:00Z\""));
    }

    @Test
    void leaveWaitlistDoesNotPromoteEvenWhenSeatIsFree() {
        // 历史脏态：未满却有候补行。退出不得借机补位（补位唯一入口仍是 promoteOne()）。
        Long lectureId = createLecture(5, NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)));
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);

        lectureService.leaveWaitlist(lectureId, 101L);

        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1L, queryLong("SELECT student_id FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(102L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, queryInt("SELECT seq FROM audit_log WHERE action = 'leave'"),
                "删除前 101 排第 1 位");
    }

    @Test
    void leaveWaitlistWithoutEntryReturns404AndWritesNothing() {
        Long lectureId = createLecture(1, NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)));
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.leaveWaitlist(lectureId, 999L));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void leaveWaitlistAtDeadlineReturns409AndKeepsRows() {
        // 截止时刻起视为关闭：now == reg_deadline 必须拒绝。
        Long lectureId = createLecture(1, NOW.minus(Duration.ofHours(1)), NOW);
        insertWaitlist(lectureId, 101L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.leaveWaitlist(lectureId, 101L));

        assertEquals("REG_WINDOW_CLOSED", ex.getCode());
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void leaveWaitlistBeforeOpenReturns409AndKeepsRows() {
        Long lectureId = createLecture(1, NOW.plus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(2)));
        insertWaitlist(lectureId, 101L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.leaveWaitlist(lectureId, 101L));

        assertEquals("REG_WINDOW_CLOSED", ex.getCode());
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void leaveWaitlistNonexistentLectureReturns404() {
        BizException ex = assertThrows(BizException.class,
                () -> lectureService.leaveWaitlist(999L, 101L));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void leaveWaitlistWithNullRegOpenAtSucceedsWithinDeadline() {
        // reg_open_at 可空 = 发布即开放（无下限）；只要未到截止即可退出。
        Long lectureId = createLecture(1, null, NOW.plus(Duration.ofHours(1)));
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);

        lectureService.leaveWaitlist(lectureId, 101L);

        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, auditCount(lectureId, "leave"));
        assertEquals(101L, queryLong("SELECT actor_id FROM audit_log WHERE action = 'leave'"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void leaveWaitlistWithDirtyRegistrationOnlyDeletesWaitlistRow() {
        // 历史脏行：学生同时已报名 + 已候补。退出只删候补行、写 leave 审计，报名行与报名数不动。
        Long lectureId = createLecture(1, NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)));
        insertRegistration(lectureId, 101L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);

        lectureService.leaveWaitlist(lectureId, 101L);

        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ? AND student_id = ?",
                lectureId, 101L));
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ? AND student_id = ?",
                lectureId, 101L));
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, auditCount(lectureId, "leave"));
        assertEquals(101L, queryLong("SELECT actor_id FROM audit_log WHERE action = 'leave'"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void leaveWaitlistWhenDeleteAffectsZeroRowsReturns404AndWritesNoAudit() {
        // 查得行但删除影响 0 行（并发已消费）：404，且不写审计/通知。
        Lecture lecture = new Lecture();
        lecture.setId(7L);
        lecture.setTitle("满员讲座");
        lecture.setRegOpenAt(NOW.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(NOW.plus(Duration.ofHours(1)));

        WaitlistEntry entry = new WaitlistEntry();
        entry.setId(11L);
        entry.setLectureId(7L);
        entry.setStudentId(101L);
        entry.setCohort("normal");
        entry.setSortTs(T1);
        entry.setJoinedAt(T1);

        LectureMapper lectureMapperMock = mock(LectureMapper.class);
        WaitlistMapper waitlistMapperMock = mock(WaitlistMapper.class);
        AuditLogMapper auditLogMapperMock = mock(AuditLogMapper.class);
        NotificationMapper notificationMapperMock = mock(NotificationMapper.class);
        when(lectureMapperMock.lockLectureById(7L)).thenReturn(lecture);
        when(waitlistMapperMock.findByLectureAndStudent(7L, 101L)).thenReturn(entry);
        when(waitlistMapperMock.findSeqNumber(7L, 101L)).thenReturn(1);
        when(waitlistMapperMock.deleteByLectureAndStudent(7L, 101L)).thenReturn(0);

        LectureService service = new LectureService(
                lectureMapperMock, mock(RegistrationMapper.class), waitlistMapperMock,
                notificationMapperMock, mock(UserMapper.class), auditLogMapperMock,
                new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

        BizException ex = assertThrows(BizException.class, () -> service.leaveWaitlist(7L, 101L));

        assertEquals("NOT_FOUND", ex.getCode());
        verify(auditLogMapperMock, never()).insert(any());
        verify(notificationMapperMock, never()).insert(any());
    }

    private Long createLecture(int capacity, Instant regOpenAt, Instant regDeadline) {
        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(NOW.plus(Duration.ofHours(4)));
        lecture.setEndAt(NOW.plus(Duration.ofHours(6)));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(2)));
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
