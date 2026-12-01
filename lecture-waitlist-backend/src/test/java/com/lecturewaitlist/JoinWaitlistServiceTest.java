package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * 2-1 joinWaitlist 服务集成测试（真实 mappers + H2 MODE=MySQL，非 Mockito）。
 * 断言：满员后两次顺序候补返回位置 1、2；落库 waitlist_entry 行 cohort='normal' 且 sort_ts = joined_at。
 * 2-5：每次加入写一条 join 审计（actor/seq/cohort/sort_ts/after 行快照），且审计失败时候补写入整体回滚（规则 10）。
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
@Sql(scripts = "/cancelpromotion-schema.sql")
class JoinWaitlistServiceTest {

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @MockitoSpyBean
    private AuditLogMapper auditLogMapper;

    @Test
    void joinWaitlistPersistsNormalEntryAndReturnsSequentialPositions() {
        Instant now = clock.instant();
        Long lectureId = createFullLecture(now);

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

        // 2-5：每次加入写一条 join 审计（同事务），seq/actor/cohort/sort_ts/before/after 完整。
        assertEquals(2, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ? AND action = 'join'", lectureId));
        assertEquals("user", queryString("SELECT actor_type FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1"));
        assertEquals(101L, queryLong("SELECT actor_id FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1"));
        assertEquals(1, queryInt("SELECT seq FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1"));
        assertEquals(2, queryInt("SELECT seq FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1 OFFSET 1"));
        assertEquals("normal", queryString("SELECT cohort FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1"));
        assertEquals("normal", queryString("SELECT cohort FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1 OFFSET 1"));
        assertNull(queryString("SELECT before FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1"),
                "join 审计不写 before");

        Long firstWaitlistId = queryLong(
                "SELECT id FROM waitlist_entry WHERE lecture_id = ? AND student_id = ?", lectureId, 101L);
        String firstAfter = queryString("SELECT after FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1");
        assertTrue(firstAfter.contains("\"id\":" + firstWaitlistId), "after 必须含候补行 id（回放配对键）");
        assertTrue(firstAfter.contains("\"studentId\":101"));
        assertTrue(firstAfter.contains("\"cohort\":\"normal\""));
        assertTrue(firstAfter.contains("\"sortTs\":"));
        assertTrue(firstAfter.contains("\"joinedAt\":"));

        String secondAfter = queryString("SELECT after FROM audit_log WHERE action = 'join' ORDER BY id LIMIT 1 OFFSET 1");
        assertTrue(secondAfter.contains("\"studentId\":102"));
    }

    @Test
    void joinAuditFailureRollsBackWaitlistInsert() {
        // 规则 10：join 审计与候补写入同事务——审计失败则候补行一并回滚。
        Long lectureId = createFullLecture(clock.instant());
        doThrow(new IllegalStateException("审计写入失败")).when(auditLogMapper).insert(any());

        assertThrows(IllegalStateException.class, () -> lectureService.joinWaitlist(lectureId, 101L));

        assertEquals(0, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ?", lectureId));
    }

    private Long createFullLecture(Instant now) {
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
        return lectureId;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int queryInt(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private Long queryLong(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Long.class, args);
    }

    private String queryString(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }
}
