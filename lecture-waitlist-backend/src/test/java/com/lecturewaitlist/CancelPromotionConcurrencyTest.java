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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2-2/2-3 补位并发幂等（NFR-2/规则 18/19）：并发触发取消只补一人，不二次补位。
 * 环境：无 Docker/本地 MySQL，用 H2（MODE=MySQL）+ 真实 Hikari 连接池近似 InnoDB 行锁；
 * 写事务第一步 {@code SELECT ... FOR UPDATE} 锁 lecture 行串行化，队首原子消费（DELETE 影响行数=1）兜底幂等；
 * 2-3 空位守卫（锁内 COUNT ≥ capacity 即返回）使多空位并发释放只按实际空位数补入。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cancelpromotionconcurrency;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class CancelPromotionConcurrencyTest {

    private static final Instant FIRST_ENTERED = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant SECOND_ENTERED = Instant.parse("2026-12-01T07:10:00Z");
    private static final Instant THIRD_ENTERED = Instant.parse("2026-12-01T07:20:00Z");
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
    void duplicateCancelOfSameRegistrationPromotesOnlyOnce() throws Exception {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L);
        insertWaitlist(lectureId, 101L);

        List<String> results = runAll(List.of(
                () -> cancel(lectureId, 1L),
                () -> cancel(lectureId, 1L)));

        Collections.sort(results);
        assertEquals(List.of("NOT_FOUND", "OK"), results, "同一报名重复取消：一个成功、一个 404");

        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(101L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals("promoted", jdbcTemplate.queryForObject(
                "SELECT source FROM registration WHERE lecture_id = ?", String.class, lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(1, auditCount(lectureId, "cancel"));
    }

    @Test
    void twoCancelsWithSingleWaitlistPromotesOnlyOnce() throws Exception {
        Long lectureId = createLecture(2);
        insertRegistration(lectureId, 1L);
        insertRegistration(lectureId, 2L);
        insertWaitlist(lectureId, 101L);

        List<String> results = runAll(List.of(
                () -> cancel(lectureId, 1L),
                () -> cancel(lectureId, 2L)));

        assertEquals(List.of("OK", "OK"), results, "两个不同报名并发取消都应成功");

        // 两个空位只补 1 人：锁串行下 registration 依次为 2 → 1 → 2 → 1，多余空位保留。
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(101L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(2, auditCount(lectureId, "cancel"));
    }

    @Test
    void threeConcurrentCancelsWithThreeWaitlistersPromoteAllInQueueOrder() throws Exception {
        Long lectureId = createLecture(3);
        insertRegistration(lectureId, 1L);
        insertRegistration(lectureId, 2L);
        insertRegistration(lectureId, 3L);
        insertWaitlist(lectureId, 101L, "normal", SECOND_ENTERED);
        insertWaitlist(lectureId, 102L, "front", THIRD_ENTERED);   // front 优先
        insertWaitlist(lectureId, 103L, "normal", FIRST_ENTERED);

        List<String> results = runAll(List.of(
                () -> cancel(lectureId, 1L),
                () -> cancel(lectureId, 2L),
                () -> cancel(lectureId, 3L)));

        assertEquals(List.of("OK", "OK", "OK"), results, "三个不同报名并发取消都应成功");

        // 三个空位恰被三个候补填满：无重无漏，全部为 promoted。
        assertEquals(3, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(List.of(101L, 102L, 103L), jdbcTemplate.queryForList(
                "SELECT student_id FROM registration WHERE lecture_id = ? ORDER BY student_id",
                Long.class, lectureId));
        assertEquals(3, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ? AND source = 'promoted'",
                lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(3, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 101L));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 102L));
        assertEquals(1, count("SELECT COUNT(*) FROM notification WHERE user_id = ?", 103L));
        assertEquals(3, auditCount(lectureId, "promote"));
        assertEquals(3, auditCount(lectureId, "cancel"));

        // 锁串行下每次取当前队首：front 102 → normal 中 sort_ts 最早 103 → 101。
        List<String> promoteBefores = jdbcTemplate.queryForList(
                "SELECT before FROM audit_log WHERE lecture_id = ? AND action = 'promote' ORDER BY id",
                String.class, lectureId);
        assertEquals(3, promoteBefores.size());
        assertTrue(promoteBefores.get(0).contains("\"studentId\":102"));
        assertTrue(promoteBefores.get(1).contains("\"studentId\":103"));
        assertTrue(promoteBefores.get(2).contains("\"studentId\":101"));
    }

    @Test
    void twoConcurrentTriggersForSameSlotPromoteExactlyOnce() throws Exception {
        // 容量 1、无报名、1 名候补：两个触发者各自开事务锁 lecture 行并调用 promoteOne()，
        // 空位守卫 + 锁串行下恰一个补位成功（true），另一个返回 false，不二次补位。
        Long lectureId = createLecture(1);
        insertWaitlist(lectureId, 101L);

        List<String> results = runAll(List.of(
                () -> promote(lectureId),
                () -> promote(lectureId)));

        Collections.sort(results);
        assertEquals(List.of("FALSE", "OK"), results, "同一空位被双触发：恰一个成功、一个守卫拒绝");

        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(101L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals("promoted", jdbcTemplate.queryForObject(
                "SELECT source FROM registration WHERE lecture_id = ?", String.class, lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(101L, jdbcTemplate.queryForObject("SELECT user_id FROM notification", Long.class));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(0, auditCount(lectureId, "cancel"));
    }

    private String cancel(Long lectureId, Long studentId) {
        try {
            lectureService.cancelRegistration(lectureId, studentId);
            return "OK";
        } catch (BizException e) {
            return e.getCode();
        }
    }

    /**
     * 模拟补位触发者：各自开事务，第一步按规则 3/17 锁 lecture 行，再调用不加 {@code @Transactional} 的补位入口。
     */
    private String promote(Long lectureId) {
        Boolean promoted = new TransactionTemplate(transactionManager).execute(status -> {
            Lecture lecture = lectureMapper.lockLectureById(lectureId);
            return lectureService.promoteOne(lecture, clock.instant());
        });
        return Boolean.TRUE.equals(promoted) ? "OK" : "FALSE";
    }

    private List<String> runAll(List<Callable<String>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Callable<String> task : tasks) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return task.call();
            }));
        }
        ready.await(30, TimeUnit.SECONDS);
        start.countDown();
        List<String> results = new ArrayList<>();
        for (Future<String> future : futures) {
            results.add(future.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return results;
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

    private void insertRegistration(Long lectureId, Long studentId) {
        // JdbcTemplate 绑定 Instant 会按 JVM 默认时区写墙钟，故以 UTC 文本写入，与 UtcInstantTypeHandler 一致。
        String utc = UTC_TEXT.format(FIRST_ENTERED);
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private void insertWaitlist(Long lectureId, Long studentId) {
        insertWaitlist(lectureId, studentId, "normal", FIRST_ENTERED);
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
}
