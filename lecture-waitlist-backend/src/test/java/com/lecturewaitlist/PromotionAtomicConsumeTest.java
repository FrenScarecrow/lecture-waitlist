package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * 规则 18：补位原子消费影响行数为 0 时不 INSERT（幂等落点）。
 * 用 mock 的 {@link WaitlistMapper} 模拟「队首已取出但已被其他事务消费」的竞态：
 * {@code selectHeadForUpdate} 返回队首、{@code deleteByIdAndLecture} 返回 0，断言不写报名/通知/promote 审计。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:promotionatomicconsume;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/cancelpromotion-schema.sql")
class PromotionAtomicConsumeTest {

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private WaitlistMapper waitlistMapper;

    @Test
    void atomicConsumeZeroRowsDoesNotInsertPromotedRegistration() {
        Long lectureId = createLecture(1);
        insertRegistration(lectureId, 1L, T1);
        insertWaitlist(lectureId, 101L, T2);

        // 队首被取出，但消费时影响行数为 0（已被并发事务删除）。
        WaitlistEntry head = new WaitlistEntry();
        head.setId(500L);
        head.setLectureId(lectureId);
        head.setStudentId(101L);
        head.setCohort("normal");
        head.setSortTs(T2);
        head.setJoinedAt(T2);
        when(waitlistMapper.selectHeadForUpdate(lectureId)).thenReturn(head);
        when(waitlistMapper.deleteByIdAndLecture(500L, lectureId)).thenReturn(0);

        lectureService.cancelRegistration(lectureId, 1L);

        // 取消者报名已删，但被补学生不产生报名（原子消费失败不 INSERT）。
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE student_id = ?", 101L));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, auditCount(lectureId, "promote"));
        assertEquals(1, auditCount(lectureId, "cancel"));
        // 真实候补行仍在（mock 的 delete 未落库）。
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
    }

    @Test
    void promoteOneReturnsFalseWhenAtomicConsumeAffectsZeroRows() {
        Long lectureId = createLecture(1);
        insertWaitlist(lectureId, 101L, T2);

        WaitlistEntry head = new WaitlistEntry();
        head.setId(500L);
        head.setLectureId(lectureId);
        head.setStudentId(101L);
        head.setCohort("normal");
        head.setSortTs(T2);
        head.setJoinedAt(T2);
        when(waitlistMapper.selectHeadForUpdate(lectureId)).thenReturn(head);
        when(waitlistMapper.deleteByIdAndLecture(500L, lectureId)).thenReturn(0);

        Boolean promoted = new TransactionTemplate(transactionManager).execute(status -> {
            Lecture lecture = lectureMapper.lockLectureById(lectureId);
            return lectureService.promoteOne(lecture, T2);
        });

        assertEquals(Boolean.FALSE, promoted);
        assertEquals(0, count("SELECT COUNT(*) FROM registration"));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, auditCount(lectureId, "promote"));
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

    private int auditCount(Long lectureId, String action) {
        return count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ? AND action = ?", lectureId, action);
    }
}
