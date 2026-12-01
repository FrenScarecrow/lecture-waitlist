package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2-3 补位幂等与重复触发防护（真实 mappers + H2 MODE=MySQL + {@code @Sql} 建表，非 Mockito）。
 * 覆盖 I/O 矩阵：有空位补队首、无空位守卫不消费、重复触发只补一人、无候补返回 false；
 * 孤儿自愈：孤儿队首删脏行后补下一位、取消者本人是孤儿队首时不被补回；
 * 多空位按 {@code (cohort, sort_ts, id)} 顺序补入、promoted 报名↔promote 审计↔通知 1:1；
 * 测试 schema（镜像 V1 的 {@code UNIQUE(lecture_id, student_id)}，V1 未在本故事改动）仍拒绝重复行。
 * 规则 19：时间经注入 {@link Clock}。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:promotionidempotency;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class PromotionIdempotencyServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-01T06:50:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final Instant T3 = Instant.parse("2026-12-01T07:20:00Z");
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
    void promoteOneWithFreeSlotConsumesHeadAndWritesOneOfEach() {
        Long lectureId = createLecture(1);
        insertWaitlist(lectureId, 301L, "normal", T1);

        assertTrue(promote(lectureId));

        assertEquals(List.of(301L), registrationStudentIds(lectureId));
        assertEquals("promoted", sourceOf(lectureId, 301L));
        assertEquals(T1, firstEnteredAtOf(lectureId, 301L));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 301L));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(0, auditCount(lectureId, "cancel"));
    }

    @Test
    void promoteOneWhenNoFreeSlotReturnsFalseWithoutConsumingOrWriting() {
        // 空位已被占满（模拟重复触发/重试时第一次已补入）：守卫先于取向，不消费、不写任何行。
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);

        assertFalse(promote(lectureId));

        assertEquals(List.of(1L), registrationStudentIds(lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(101L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void duplicateTriggerOfSameSlotPromotesOnlyOnce() {
        // 取消释放唯一空位 → 第一次补位成功；随后重复触发（第二次调用）必须返回 false。
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);

        lectureService.cancelRegistration(lectureId, 1L);
        assertFalse(promote(lectureId));

        assertEquals(List.of(101L), registrationStudentIds(lectureId));
        assertEquals("promoted", sourceOf(lectureId, 101L));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(102L, queryLong("SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(101L, queryLong("SELECT user_id FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(1, auditCount(lectureId, "cancel"));
    }

    @Test
    void orphanHeadIsDeletedAndNextCandidatePromoted() {
        // 队首 student 2 已报名却仍在候补（历史脏行）：取消 student 1 后应跳过并删除脏行，补入 101。
        Long lectureId = createLecture(2);
        insertRegistration(lectureId, 1L, T0);
        insertRegistration(lectureId, 2L, T0);
        insertWaitlist(lectureId, 2L, "normal", T1);   // 孤儿队首
        insertWaitlist(lectureId, 101L, "normal", T2);

        lectureService.cancelRegistration(lectureId, 1L);

        assertEquals(List.of(2L, 101L), registrationStudentIds(lectureId));
        assertEquals("direct", sourceOf(lectureId, 2L));
        assertEquals("promoted", sourceOf(lectureId, 101L));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(101L, queryLong("SELECT user_id FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(1, auditCount(lectureId, "cancel"));
    }

    @Test
    void cancellerWhoIsOrphanHeadIsNotPromotedBack() {
        // 取消者本人既是报名者又是队首脏候补：删除报名后其候补行不再是「孤儿」，若不先清理会被补回自己。
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T0);
        insertWaitlist(lectureId, 1L, "normal", T0);    // 取消者自带的脏候补行，排队首
        insertWaitlist(lectureId, 101L, "normal", T1);

        lectureService.cancelRegistration(lectureId, 1L);

        assertEquals(List.of(101L), registrationStudentIds(lectureId));
        assertEquals("promoted", sourceOf(lectureId, 101L));
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ? AND student_id = ?", lectureId, 1L));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(101L, queryLong("SELECT user_id FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertTrue(promoteBeforeOfOnlyAudit(lectureId).contains("\"studentId\":101"));
    }

    @Test
    void cancelCleanupRemovesOnlyCancellersWaitlistRowWhenNotHead() {
        // lectureId ≠ studentId，且取消者脏候补行不在队首：清理只按 (lectureId, studentId) 删自己那行，
        // 队首的另一名 front 候补正常补入，不被误删。
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 7L, T0);
        insertWaitlist(lectureId, 8L, "front", T2);    // 队首：他人
        insertWaitlist(lectureId, 7L, "normal", T1);   // 取消者的脏候补行，非队首

        lectureService.cancelRegistration(lectureId, 7L);

        assertEquals(List.of(8L), registrationStudentIds(lectureId));
        assertEquals("promoted", sourceOf(lectureId, 8L));
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ? AND student_id = ?",
                lectureId, 7L));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(8L, queryLong("SELECT user_id FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertTrue(promoteBeforeOfOnlyAudit(lectureId).contains("\"studentId\":8"));
    }

    @Test
    void consecutiveOrphanHeadsAreAllRemovedBeforePromotingCleanCandidate() {
        // 连续两个孤儿队首：循环必须逐个删除后再补入干净候选，不能只处理一个。
        Long lectureId = createLecture(3);
        insertRegistration(lectureId, 1L, T0);   // 取消者
        insertRegistration(lectureId, 2L, T0);
        insertRegistration(lectureId, 3L, T0);
        insertWaitlist(lectureId, 2L, "normal", T1);    // 孤儿队首 1
        insertWaitlist(lectureId, 3L, "normal", T2);    // 孤儿队首 2
        insertWaitlist(lectureId, 101L, "normal", T3);  // 干净候选

        assertDoesNotThrow(() -> lectureService.cancelRegistration(lectureId, 1L));

        assertEquals(List.of(2L, 3L, 101L), registrationStudentIds(lectureId));
        assertEquals("promoted", sourceOf(lectureId, 101L));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(101L, queryLong("SELECT user_id FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertTrue(promoteBeforeOfOnlyAudit(lectureId).contains("\"studentId\":101"));
        assertEquals(1, auditCount(lectureId, "cancel"));
    }

    @Test
    void promoteOneReturnsFalseAndWritesNothingWhenQueueIsAllOrphans() {
        // 候补队列全是孤儿、无干净候选：删完脏行后返回 false，不 INSERT 报名、不写通知/promote 审计。
        Long lectureId = createLecture(3);
        insertRegistration(lectureId, 2L, T0);
        insertRegistration(lectureId, 3L, T0);
        insertWaitlist(lectureId, 2L, "normal", T1);
        insertWaitlist(lectureId, 3L, "normal", T2);

        assertFalse(promote(lectureId));

        assertEquals(List.of(2L, 3L), registrationStudentIds(lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, auditCount(lectureId, "promote"));
    }

    @Test
    void multipleReleasedSlotsPromoteInQueueOrderWithOneToOneAuditAndNotification() {
        // 两个空位依次释放：先 front（102），再 normal 中 sort_ts 最早者（103）；101 留在候补。
        Long lectureId = createLecture(2);
        insertRegistration(lectureId, 1L, T0);
        insertRegistration(lectureId, 2L, T0);
        insertWaitlist(lectureId, 101L, "normal", T2);
        insertWaitlist(lectureId, 102L, "front", T3);
        insertWaitlist(lectureId, 103L, "normal", T1);

        lectureService.cancelRegistration(lectureId, 1L);
        lectureService.cancelRegistration(lectureId, 2L);

        assertEquals(List.of(102L, 103L), registrationStudentIds(lectureId));
        assertEquals("promoted", sourceOf(lectureId, 102L));
        assertEquals("promoted", sourceOf(lectureId, 103L));
        assertEquals(T3, firstEnteredAtOf(lectureId, 102L));
        assertEquals(T1, firstEnteredAtOf(lectureId, 103L));
        assertEquals(List.of(101L), waitlistStudentIds(lectureId));

        // promoted 报名 ↔ promote 审计 ↔ 通知 1:1，且审计按补位顺序记录队首。
        assertEquals(2, count("SELECT COUNT(*) FROM notification"));
        assertEquals(2, auditCount(lectureId, "promote"));
        assertEquals(2, auditCount(lectureId, "cancel"));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 102L));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 103L));
        List<String> promoteBefores = jdbcTemplate.queryForList(
                "SELECT before FROM audit_log WHERE lecture_id = ? AND action = 'promote' ORDER BY id",
                String.class, lectureId);
        assertEquals(2, promoteBefores.size());
        assertTrue(promoteBefores.get(0).contains("\"studentId\":102"));
        assertTrue(promoteBefores.get(1).contains("\"studentId\":103"));

        // 两个空位已被补满：再次触发仍是守卫拒绝，101 不被额外消费。
        assertFalse(promote(lectureId));
        assertEquals(List.of(101L), waitlistStudentIds(lectureId));
        assertEquals(2, count("SELECT COUNT(*) FROM notification"));
        assertEquals(2, auditCount(lectureId, "promote"));
    }

    @Test
    void promoteOneReturnsFalseWhenNoWaitlist() {
        Long lectureId = createLecture(1);

        assertFalse(promote(lectureId));

        assertEquals(0, count("SELECT COUNT(*) FROM registration"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void uniqueConstraintsRejectDuplicateRegistrationAndWaitlistRows() {
        // 测试 DDL（cancelpromotion-schema.sql）镜像 V1 的 UNIQUE(lecture_id, student_id)；
        // 本故事不改 V1/约束（规则 9），此处验证镜像约束仍拒绝同一讲座同一学生的重复行。
        String utc = UTC_TEXT.format(T1);
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                1L, 101L, utc, utc);
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                1L, 101L, utc, utc));

        jdbcTemplate.update("INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, 'normal', ?, ?)",
                1L, 101L, utc, utc);
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, 'normal', ?, ?)",
                1L, 101L, utc, utc));
    }

    /**
     * 模拟调用方（取消/扩容）事务：先按规则 3/17 锁 lecture 行，再调用不加 {@code @Transactional} 的补位入口。
     */
    private boolean promote(Long lectureId) {
        Boolean promoted = new TransactionTemplate(transactionManager).execute(status -> {
            Lecture lecture = lectureMapper.lockLectureById(lectureId);
            return lectureService.promoteOne(lecture, clock.instant());
        });
        return Boolean.TRUE.equals(promoted);
    }

    private Long createLecture(int capacity) {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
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

    private List<Long> registrationStudentIds(Long lectureId) {
        return jdbcTemplate.queryForList(
                "SELECT student_id FROM registration WHERE lecture_id = ? ORDER BY student_id",
                Long.class, lectureId);
    }

    private List<Long> waitlistStudentIds(Long lectureId) {
        return jdbcTemplate.queryForList(
                "SELECT student_id FROM waitlist_entry WHERE lecture_id = ? ORDER BY student_id",
                Long.class, lectureId);
    }

    private String sourceOf(Long lectureId, Long studentId) {
        return queryString("SELECT source FROM registration WHERE lecture_id = ? AND student_id = ?",
                lectureId, studentId);
    }

    private Instant firstEnteredAtOf(Long lectureId, Long studentId) {
        return ts("SELECT first_entered_at FROM registration WHERE lecture_id = ? AND student_id = ?",
                lectureId, studentId);
    }

    private String promoteBeforeOfOnlyAudit(Long lectureId) {
        return queryString("SELECT before FROM audit_log WHERE lecture_id = ? AND action = 'promote'", lectureId);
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
