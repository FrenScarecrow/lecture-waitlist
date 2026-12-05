package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.ResizeCapacityResult;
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
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 3-1 扩容并发（NFR-2/规则 19）：两请求同时把容量 1→2，锁串行下只补 1 人。
 * 环境：H2（MODE=MySQL）+ 真实 Hikari 连接池近似 InnoDB 行锁；写事务第一步
 * {@code SELECT ... FOR UPDATE} 锁 lecture 行串行化，后到请求看到容量已为 2，按「容量不变 no-op」返回。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:capacityadjustmentconcurrency;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class CapacityAdjustmentConcurrencyTest {

    private static final Instant FIRST_ENTERED = Instant.parse("2026-12-01T07:00:00Z");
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
    void twoConcurrentExpansionsPromoteOnlyOnce() throws Exception {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L);
        insertWaitlist(lectureId, 101L);

        List<Integer> results = runAll(List.of(
                () -> resize(lectureId, 2),
                () -> resize(lectureId, 2)));

        // 一个真正扩容并补 1 人，另一个容量已相同按 no-op 返回。
        results.sort(Integer::compareTo);
        assertEquals(List.of(0, 1), results, "两个并发扩容：一个补位 1 人、一个 no-op");

        assertEquals(2, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(101L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ? AND source = 'promoted'",
                Long.class, lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM notification"));
        assertEquals(1, auditCount(lectureId, "promote"));
        assertEquals(1, auditCount(lectureId, "resize"), "后到请求容量不变，不产生 resize 审计");
    }

    private int resize(Long lectureId, int capacity) {
        ResizeCapacityResult result = lectureService.resizeCapacity(1L, lectureId, capacity);
        return result.movedCount() + result.promotedCount();
    }

    private List<Integer> runAll(List<Callable<Integer>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> task : tasks) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return task.call();
            }));
        }
        ready.await(30, TimeUnit.SECONDS);
        start.countDown();
        List<Integer> results = new ArrayList<>();
        for (Future<Integer> future : futures) {
            results.add(future.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return results;
    }

    private Long createLecture(int capacity) {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("并发容量讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(now.minus(Duration.ofHours(2)));
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertRegistration(Long lectureId, Long studentId) {
        String utc = UTC_TEXT.format(FIRST_ENTERED);
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private void insertWaitlist(Long lectureId, Long studentId) {
        String utc = UTC_TEXT.format(FIRST_ENTERED);
        jdbcTemplate.update("INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, 'normal', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int auditCount(Long lectureId, String action) {
        return count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ? AND action = ?", lectureId, action);
    }
}
