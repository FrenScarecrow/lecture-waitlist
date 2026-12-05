package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.ResizeCapacityResult;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.LectureMapper;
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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 3-1 容量调整服务集成测试（真实 mappers + H2 MODE=MySQL，非 Mockito，固定 {@link Clock}）。
 * 覆盖 I/O 矩阵：扩容按候补顺序补位、扩容无候补、缩容移出后报名者入 front、缩容不超员、
 * 缩容与存量 normal 候补的相对顺序、窗口外 409、讲座不存在 404、容量不变 no-op、审计/通知落库。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:capacityadjustmentservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
@Import(CapacityAdjustmentServiceTest.FixedClockConfig.class)
class CapacityAdjustmentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final Instant T3 = Instant.parse("2026-12-01T07:20:00Z");
    private static final Instant T4 = Instant.parse("2026-12-01T07:30:00Z");
    private static final Instant T5 = Instant.parse("2026-12-01T07:40:00Z");
    private static final DateTimeFormatter UTC_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private WaitlistMapper waitlistMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void expandWithWaitlistPromotesInQueueOrder() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "front", T2);
        insertWaitlist(lectureId, 103L, "normal", T3);

        ResizeCapacityResult result = lectureService.resizeCapacity(9L, lectureId, 3);

        assertEquals(1, result.previousCapacity());
        assertEquals(3, result.capacity());
        assertEquals(3, result.registeredCount());
        assertEquals(1, result.waitlistedCount());
        assertEquals(2, result.promotedCount());
        assertEquals(0, result.movedCount());

        // 队列顺序：front 102 先，normal 中 sort_ts 最早的 101 次之；103 仍候补。
        List<Long> registered = jdbcTemplate.queryForList(
                "SELECT student_id FROM registration WHERE lecture_id = ? ORDER BY student_id",
                Long.class, lectureId);
        assertEquals(List.of(1L, 101L, 102L), registered);
        assertEquals(103L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));

        // 补位通知：每人 1 条，文案固定、未读。
        assertEquals(2, count("SELECT COUNT(*) FROM notification"));
        assertEquals("您已补位成功：《容量讲座》", queryString("SELECT text FROM notification WHERE user_id = ?", 102L));

        // resize 审计与业务同事务：管理员为操作人，before/after 含容量与计数。
        assertEquals(1, auditCount(lectureId, "resize"));
        assertEquals("user", queryString("SELECT actor_type FROM audit_log WHERE action = 'resize'"));
        assertEquals(9L, queryLong("SELECT actor_id FROM audit_log WHERE action = 'resize'"));
        String before = queryString("SELECT before FROM audit_log WHERE action = 'resize'");
        assertTrue(before.contains("\"capacity\":1"));
        assertTrue(before.contains("\"registeredCount\":1"));
        assertTrue(before.contains("\"waitlistedCount\":3"));
        String after = queryString("SELECT after FROM audit_log WHERE action = 'resize'");
        assertTrue(after.contains("\"capacity\":3"));
        assertTrue(after.contains("\"registeredCount\":3"));
        assertTrue(after.contains("\"waitlistedCount\":1"));
        assertTrue(after.contains("\"promotedCount\":2"));
        assertTrue(after.contains("\"moved\":[]"));
    }

    @Test
    void expandWithoutWaitlistOnlyChangesCapacity() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);

        ResizeCapacityResult result = lectureService.resizeCapacity(9L, lectureId, 5);

        assertEquals(1, result.registeredCount());
        assertEquals(0, result.waitlistedCount());
        assertEquals(0, result.promotedCount());
        assertEquals(5, queryInt("SELECT capacity FROM lecture WHERE id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, auditCount(lectureId, "resize"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void shrinkMovesLatestRegistrationsToFront() {
        Long lectureId = createLecture(5);
        insertRegistration(lectureId, 1L, T1);
        insertRegistration(lectureId, 2L, T2);
        insertRegistration(lectureId, 3L, T3);
        insertRegistration(lectureId, 4L, T4);
        insertRegistration(lectureId, 5L, T5);

        ResizeCapacityResult result = lectureService.resizeCapacity(9L, lectureId, 2);

        assertEquals(5, result.previousCapacity());
        assertEquals(2, result.capacity());
        assertEquals(2, result.registeredCount());
        assertEquals(3, result.waitlistedCount());
        assertEquals(0, result.promotedCount());
        assertEquals(3, result.movedCount());

        // A 保留，B 等后报名 3 人移出。
        assertEquals(List.of(1L, 2L), jdbcTemplate.queryForList(
                "SELECT student_id FROM registration WHERE lecture_id = ? ORDER BY student_id",
                Long.class, lectureId));

        // 移入者均为 front，队列内部按 first_entered_at 升序（等得久者在前）。
        List<WaitlistEntry> entries = waitlistMapper.findByLectureOrdered(lectureId);
        assertEquals(List.of(3L, 4L, 5L), entries.stream().map(WaitlistEntry::getStudentId).toList());
        assertTrue(entries.stream().allMatch(e -> "front".equals(e.getCohort())));
        assertEquals(T3, entries.get(0).getSortTs());
        assertEquals(T4, entries.get(1).getSortTs());
        assertEquals(T5, entries.get(2).getSortTs());
        assertTrue(entries.stream().allMatch(e -> NOW.equals(e.getJoinedAt())));

        // 不触发补位；移出者各收 1 条固定文案通知。
        assertEquals(0, auditCount(lectureId, "promote"));
        assertEquals(3, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ? AND text = ?",
                5L, "讲座容量调整，您的报名已转入候补队列"));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ? AND text = ?",
                4L, "讲座容量调整，您的报名已转入候补队列"));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ? AND text = ?",
                3L, "讲座容量调整，您的报名已转入候补队列"));

        // after.moved 含 waitlistEntryId，供 2-5 配对后续 promote/leave/clear 事件。
        String after = queryString("SELECT after FROM audit_log WHERE action = 'resize'");
        assertTrue(after.contains("\"studentId\":5"));
        assertTrue(after.contains("\"registrationId\""));
        assertTrue(after.contains("\"waitlistEntryId\""));
        assertTrue(after.contains("\"sortTs\":\"2026-12-01T07:40:00Z\""));
        assertTrue(after.contains("\"joinedAt\":\"2026-12-05T08:00:00Z\""));
    }

    @Test
    void shrinkNotOverCapacityOnlyChangesCapacity() {
        Long lectureId = createLecture(5);
        insertRegistration(lectureId, 1L, T1);
        insertRegistration(lectureId, 2L, T2);

        ResizeCapacityResult result = lectureService.resizeCapacity(9L, lectureId, 4);

        assertEquals(2, result.registeredCount());
        assertEquals(0, result.waitlistedCount());
        assertEquals(0, result.movedCount());
        assertEquals(4, queryInt("SELECT capacity FROM lecture WHERE id = ?", lectureId));
        assertEquals(2, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, auditCount(lectureId, "resize"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void shrinkMovedRowsPrecedeExistingNormalWaitlist() {
        Long lectureId = createLecture(2);
        insertRegistration(lectureId, 1L, T1);
        insertRegistration(lectureId, 2L, T2);
        insertWaitlist(lectureId, 201L, "normal", T1);
        insertWaitlist(lectureId, 202L, "normal", T2);

        lectureService.resizeCapacity(9L, lectureId, 1);

        List<WaitlistEntry> entries = waitlistMapper.findByLectureOrdered(lectureId);
        assertEquals(List.of(2L, 201L, 202L), entries.stream().map(WaitlistEntry::getStudentId).toList(),
                "移入者整体排在现有 normal 候补之前");
        assertEquals("front", entries.get(0).getCohort());
    }

    @Test
    void resizeWithinWindowBoundarySucceeds() {
        // now == start_at − 60min：边界含，允许调整。
        Long lectureId = createLecture(1, NOW.plus(Duration.ofMinutes(60)));

        ResizeCapacityResult result = lectureService.resizeCapacity(9L, lectureId, 2);

        assertEquals(2, result.capacity());
    }

    @Test
    void resizeAfterCapacityWindowReturns409WithoutChanges() {
        // now > start_at − 60min：窗口关闭。
        Long lectureId = createLecture(1, NOW.plus(Duration.ofMinutes(59)));
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.resizeCapacity(9L, lectureId, 3));

        assertEquals("CAPACITY_WINDOW_CLOSED", ex.getCode());
        assertEquals(409, ex.getStatus().value());
        assertEquals(1, queryInt("SELECT capacity FROM lecture WHERE id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void resizeStartedLectureReturns409() {
        Long lectureId = createLecture(1, NOW.minus(Duration.ofMinutes(5)));

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.resizeCapacity(9L, lectureId, 2));

        assertEquals("CAPACITY_WINDOW_CLOSED", ex.getCode());
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void nonexistentLectureReturns404() {
        BizException ex = assertThrows(BizException.class,
                () -> lectureService.resizeCapacity(9L, 999L, 2));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(404, ex.getStatus().value());
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void sameCapacityIsNoOpWithoutAuditOrPromotion() {
        Long lectureId = createLecture(2);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);

        ResizeCapacityResult result = lectureService.resizeCapacity(9L, lectureId, 2);

        assertEquals(2, result.previousCapacity());
        assertEquals(2, result.capacity());
        assertEquals(1, result.registeredCount());
        assertEquals(1, result.waitlistedCount());
        assertEquals(0, result.promotedCount());
        assertEquals(0, result.movedCount());
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    private Long createLecture(int capacity) {
        return createLecture(capacity, NOW.plus(Duration.ofMinutes(61)));
    }

    private Long createLecture(int capacity, Instant startAt) {
        Lecture lecture = new Lecture();
        lecture.setTitle("容量讲座");
        lecture.setStartAt(startAt);
        lecture.setEndAt(startAt.plus(Duration.ofHours(2)));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(NOW.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(startAt.minus(Duration.ofMinutes(30)));
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(2)));
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertRegistration(Long lectureId, Long studentId, Instant at) {
        String utc = UTC_TEXT.format(at);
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

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
