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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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

/**
 * 2-2 补位并发幂等（NFR-2/规则 18/19）：并发触发取消只补一人，不二次补位。
 * 环境：无 Docker/本地 MySQL，用 H2（MODE=MySQL）+ 真实 Hikari 连接池近似 InnoDB 行锁；
 * 写事务第一步 {@code SELECT ... FOR UPDATE} 锁 lecture 行串行化，队首原子消费（DELETE 影响行数=1）兜底幂等。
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

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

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

        // 两个空位只补 1 人：registration 从 2 → 0 → 补 1，多余空位保留。
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(101L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(2, auditCount(lectureId, "cancel"));
    }

    private String cancel(Long lectureId, Long studentId) {
        try {
            lectureService.cancelRegistration(lectureId, studentId);
            return "OK";
        } catch (BizException e) {
            return e.getCode();
        }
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
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, studentId, FIRST_ENTERED, FIRST_ENTERED);
    }

    private void insertWaitlist(Long lectureId, Long studentId) {
        jdbcTemplate.update("INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, 'normal', ?, ?)",
                lectureId, studentId, FIRST_ENTERED, FIRST_ENTERED);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int auditCount(Long lectureId, String action) {
        return count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ? AND action = ?", lectureId, action);
    }
}
