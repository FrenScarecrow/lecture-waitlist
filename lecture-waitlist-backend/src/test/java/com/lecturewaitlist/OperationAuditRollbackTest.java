package com.lecturewaitlist;

import com.lecturewaitlist.controller.CreateLectureRequest;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 3-3 规则 10：审计与业务同事务——审计写入失败时发布讲座 / 报名整体回滚，不留半条记录。
 * mock {@link AuditLogMapper} 抛错，断言 lecture / registration 行均未落库。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:operationauditrollback;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class OperationAuditRollbackTest {

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @MockitoBean
    private AuditLogMapper auditLogMapper;

    @Test
    void publishAuditFailureRollsBackLecture() {
        Instant now = clock.instant();
        CreateLectureRequest request = new CreateLectureRequest(
                "回滚讲座", now.plus(Duration.ofHours(4)), now.plus(Duration.ofHours(6)),
                10, null, null, null, null);
        when(auditLogMapper.insert(any())).thenThrow(new IllegalStateException("审计写入失败"));

        assertThrows(IllegalStateException.class, () -> lectureService.create(1L, request));

        assertEquals(0, count("SELECT COUNT(*) FROM lecture"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    @Test
    void registerAuditFailureRollsBackRegistration() {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("回滚讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(10);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(now);
        lectureMapper.insert(lecture);
        when(auditLogMapper.insert(any())).thenThrow(new IllegalStateException("审计写入失败"));

        assertThrows(IllegalStateException.class, () -> lectureService.register(lecture.getId(), 2L));

        assertEquals(0, count("SELECT COUNT(*) FROM registration"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
    }

    private int count(String sql) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }
}
