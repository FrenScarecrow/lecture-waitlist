package com.lecturewaitlist;

import com.lecturewaitlist.controller.CreateLectureRequest;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 3-3 规则 10 成功路径：publish / register 审计与业务行同事务落库（真实 Mapper + H2 MODE=MySQL）。
 * 覆盖 action/actor/lectureId 与 after 快照关键字段。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:operationauditwrite;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class OperationAuditWriteTest {

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Test
    void publishWritesLectureAndAudit() {
        Instant now = clock.instant();
        CreateLectureRequest request = new CreateLectureRequest(
                "审计讲座", now.plus(Duration.ofHours(4)), now.plus(Duration.ofHours(6)),
                10, null, null, null, null);

        Lecture lecture = lectureService.create(1L, request);

        assertNotNull(lecture.getId());
        assertEquals(1, count("SELECT COUNT(*) FROM lecture WHERE id = ?", lecture.getId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ?", lecture.getId()));
        assertEquals("publish", queryString(
                "SELECT action FROM audit_log WHERE lecture_id = ?", lecture.getId()));
        assertEquals("user", queryString(
                "SELECT actor_type FROM audit_log WHERE lecture_id = ?", lecture.getId()));
        assertEquals(1L, queryLong(
                "SELECT actor_id FROM audit_log WHERE lecture_id = ?", lecture.getId()));

        String after = queryString(
                "SELECT after FROM audit_log WHERE lecture_id = ?", lecture.getId());
        assertTrue(after.contains("\"title\":\"审计讲座\""));
        assertTrue(after.contains("\"capacity\":10"));
    }

    @Test
    void registerWritesRegistrationAndAudit() {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("报名审计讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(10);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(now);
        lectureMapper.insert(lecture);

        lectureService.register(lecture.getId(), 2L);

        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lecture.getId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ?", lecture.getId()));
        assertEquals("register", queryString(
                "SELECT action FROM audit_log WHERE lecture_id = ?", lecture.getId()));
        assertEquals("user", queryString(
                "SELECT actor_type FROM audit_log WHERE lecture_id = ?", lecture.getId()));
        assertEquals(2L, queryLong(
                "SELECT actor_id FROM audit_log WHERE lecture_id = ?", lecture.getId()));

        String after = queryString(
                "SELECT after FROM audit_log WHERE lecture_id = ?", lecture.getId());
        assertTrue(after.contains("\"studentId\":2"));
        assertTrue(after.contains("\"source\":\"direct\""));
    }

    private int count(String sql, Object... args) {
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
