package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 2-4 规则 10/ADR-009：退出/清空的删除、通知、审计必须同事务——任一写入失败整体回滚。
 * ① 审计插入失败时退出：候补行不被删、无审计；
 * ② 通知插入失败时清空：整场候补行全部回滚，且不产生部分通知/审计。
 * mock {@link AuditLogMapper}/{@link NotificationMapper} 抛错，真实 mappers 验证业务行回滚。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:leaveandclearrollback;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class LeaveAndClearRollbackTest {

    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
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

    @MockitoBean
    private AuditLogMapper auditLogMapper;

    @MockitoBean
    private NotificationMapper notificationMapper;

    @Test
    void auditFailureRollsBackLeaveWaitlistDeletion() {
        Long lectureId = createLecture(
                clock.instant().minus(Duration.ofHours(1)), clock.instant().plus(Duration.ofHours(1)));
        insertWaitlist(lectureId, 101L, "normal", T1);
        when(auditLogMapper.insert(any())).thenThrow(new IllegalStateException("审计写入失败"));

        assertThrows(IllegalStateException.class,
                () -> lectureService.leaveWaitlist(lectureId, 101L));

        // 删除已执行但审计失败：事务回滚，候补行仍在。
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
    }

    @Test
    void notificationFailureRollsBackWholeLectureClear() {
        Long lectureId = createLecture(
                clock.instant().minus(Duration.ofMinutes(2)), clock.instant().minus(Duration.ofMinutes(1)));
        insertWaitlist(lectureId, 101L, "normal", T1);
        insertWaitlist(lectureId, 102L, "normal", T2);
        when(notificationMapper.insert(any())).thenThrow(new IllegalStateException("通知写入失败"));

        assertThrows(IllegalStateException.class,
                () -> lectureService.clearExpiredWaitlist(lectureId));

        // 整场回滚：两行候补都还在；首个通知失败后不再继续，审计未写。
        assertEquals(2, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        verify(notificationMapper, times(1)).insert(any());
        verify(auditLogMapper, never()).insert(any());
    }

    private Long createLecture(Instant regOpenAt, Instant regDeadline) {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(1);
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(now.minus(Duration.ofHours(2)));
        lectureMapper.insert(lecture);
        return lecture.getId();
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
}
