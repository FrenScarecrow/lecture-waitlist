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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 1-3 并发正确性（NFR-1）：100 线程抢最后一个名额。
 * 环境：无 Docker/本地 MySQL，用 H2（MODE=MySQL）+ 真实 Hikari 连接池近似 InnoDB 行锁；
 * 写事务第一步 {@code SELECT ... FOR UPDATE} 串行化，唯一约束兜底（规则 3/9/17/19）。
 * 断言：成功数恰好 1、registration 行数不超过容量。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:registrationconcurrency;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/registrationmapper-schema.sql")
class RegistrationConcurrencyTest {

    private static final int THREAD_COUNT = 100;

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Test
    void hundredThreadsCompeteForLastSeatOnlyOneWins() throws Exception {
        Instant now = clock.instant();

        Lecture lecture = new Lecture();
        lecture.setTitle("并发讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(1);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(now);
        lectureMapper.insert(lecture);
        Long lectureId = lecture.getId();

        ExecutorService pool = Executors.newFixedThreadPool(THREAD_COUNT);
        CountDownLatch ready = new CountDownLatch(THREAD_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 1; i <= THREAD_COUNT; i++) {
            long studentId = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    lectureService.register(lectureId, studentId);
                    success.incrementAndGet();
                } catch (BizException e) {
                    rejected.incrementAndGet();
                }
                return null;
            }));
        }

        ready.await(30, TimeUnit.SECONDS);
        start.countDown();
        for (Future<?> future : futures) {
            future.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(1, success.get(), "最后一个名额只能被一人占用");
        assertEquals(THREAD_COUNT - 1, rejected.get(), "其余请求应被业务拒绝");

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM registration WHERE lecture_id = ?", Integer.class, lectureId);
        assertEquals(1, rows, "registration 行数不得超过容量");
    }
}
