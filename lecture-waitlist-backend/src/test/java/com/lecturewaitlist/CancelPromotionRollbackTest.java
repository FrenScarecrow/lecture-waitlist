package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 规则 10/ADR-009：通知与补位同事务——通知写失败时取消/补位整体回滚。
 * mock {@link NotificationMapper} 抛错，断言取消者报名行、候补行仍在，且未留下任何审计。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cancelpromotionrollback;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class CancelPromotionRollbackTest {

    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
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
    private NotificationMapper notificationMapper;

    @Test
    void notificationWriteFailureRollsBackCancelAndPromotion() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, T1);
        when(notificationMapper.insert(any())).thenThrow(new IllegalStateException("通知写入失败"));

        assertThrows(IllegalStateException.class,
                () -> lectureService.cancelRegistration(lectureId, 1L));

        // 取消删除 + 补位报名 + 审计全部回滚。
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(101L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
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
        String utc = UTC_TEXT.format(firstEnteredAt);
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private void insertWaitlist(Long lectureId, Long studentId, Instant sortTs) {
        String utc = UTC_TEXT.format(sortTs);
        jdbcTemplate.update("INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, 'normal', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
