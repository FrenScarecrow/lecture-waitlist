package com.lecturewaitlist;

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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 2-1 joinWaitlist 服务集成测试（真实 mappers + H2 MODE=MySQL，非 Mockito）。
 * 断言：满员后两次顺序候补返回位置 1、2；落库 waitlist_entry 行 cohort='normal' 且 sort_ts = joined_at。
 * 环境：无 Docker/本地 MySQL，用 H2 近似 InnoDB；写事务第一步 FOR UPDATE 锁行（规则 3/17/19）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:joinwaitlistservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/joinwaitlist-schema.sql")
class JoinWaitlistServiceTest {

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Test
    void joinWaitlistPersistsNormalEntryAndReturnsSequentialPositions() {
        Instant now = clock.instant();

        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(1);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(now);
        lectureMapper.insert(lecture);
        Long lectureId = lecture.getId();

        // 占满唯一名额，使「满员」成为候补前提。
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, 1L, now, now);

        Integer first = lectureService.joinWaitlist(lectureId, 101L);
        Integer second = lectureService.joinWaitlist(lectureId, 102L);

        assertEquals(1, first, "首个候补者应排第 1 位");
        assertEquals(2, second, "第二个候补者应排第 2 位（含 id 兜底排序，不受 sort_ts 相同影响）");

        // 第一候补行：cohort=normal 且 sort_ts=joined_at（同事务同一 now）。
        assertEquals("normal", jdbcTemplate.queryForObject(
                "SELECT cohort FROM waitlist_entry WHERE lecture_id = ? AND student_id = ?",
                String.class, lectureId, 101L));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ? AND student_id = ? AND sort_ts = joined_at",
                Integer.class, lectureId, 101L));

        // 两行都已落库。
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", Integer.class, lectureId));
    }
}
