package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.LectureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 报名转让服务集成测试（真实 Mapper + H2 MODE=MySQL，固定 Clock）。
 * 覆盖：转让成功后原报名被删除、受让人写入 {@code source='transfer'} 报名、候补队列不被补位；
 * 双方各一条站内通知；{@code action='transfer'} 审计包含 before/after 快照；
 * 报名截止/未开始 409、转让人未报名 404、受让人不存在/非学生 404、转让给自己 422、
 * 受让人已报名/已候补 409，且失败均不产生任何写入。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:registrationtransfer;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = "/registrationtransfer-schema.sql")
@Import(RegistrationTransferServiceTest.FixedClockConfig.class)
class RegistrationTransferServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");
    private static final DateTimeFormatter UTC_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    private static final long SENDER_ID = 2L;
    private static final long TARGET_ID = 3L;
    private static final String TARGET_USERNAME = "20260002";

    @Autowired
    private LectureService lectureService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void transferMovesSeatAndNotifiesBothWithoutPromotingWaitlist() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 1);
        insertRegistration(lectureId, SENDER_ID);
        insertWaitlist(lectureId, 4L);

        lectureService.transferRegistration(lectureId, SENDER_ID, TARGET_USERNAME);

        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ? AND student_id = ?",
                lectureId, SENDER_ID));
        assertEquals(TARGET_ID, jdbcTemplate.queryForObject(
                "SELECT student_id FROM registration WHERE lecture_id = ?", Long.class, lectureId));
        assertEquals("transfer", jdbcTemplate.queryForObject(
                "SELECT source FROM registration WHERE lecture_id = ?", String.class, lectureId));

        // 转让不产生空位：候补队列保持原样，不触发补位。
        assertEquals(1, count("SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = ?", lectureId));
        assertEquals(4L, jdbcTemplate.queryForObject(
                "SELECT student_id FROM waitlist_entry WHERE lecture_id = ?", Long.class, lectureId));

        assertEquals(2, count("SELECT COUNT(*) FROM notification"));
        String senderText = notificationText(SENDER_ID);
        assertTrue(senderText.contains("学生二（20260002）"));
        assertTrue(senderText.contains("数据库原理"));
        String targetText = notificationText(TARGET_ID);
        assertTrue(targetText.contains("学生一（20260001）"));
        assertTrue(targetText.contains("数据库原理"));

        assertEquals(1, count("SELECT COUNT(*) FROM audit_log WHERE action = 'transfer'"));
        assertEquals(SENDER_ID, jdbcTemplate.queryForObject(
                "SELECT actor_id FROM audit_log WHERE action = 'transfer'", Long.class));
        assertEquals("user", jdbcTemplate.queryForObject(
                "SELECT actor_type FROM audit_log WHERE action = 'transfer'", String.class));
        String before = jdbcTemplate.queryForObject(
                "SELECT before FROM audit_log WHERE action = 'transfer'", String.class);
        String after = jdbcTemplate.queryForObject(
                "SELECT after FROM audit_log WHERE action = 'transfer'", String.class);
        assertTrue(before.contains("\"studentId\":" + SENDER_ID));
        assertTrue(after.contains("\"studentId\":" + TARGET_ID));
        assertTrue(after.contains("\"source\":\"transfer\""));
        assertTrue(after.contains("\"fromStudentUsername\":\"20260001\""));
    }

    @Test
    void transferAtDeadlineRejectedWithNoWrites() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW, 1);
        insertRegistration(lectureId, SENDER_ID);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, TARGET_USERNAME));

        assertEquals("REG_WINDOW_CLOSED", ex.getCode());
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertNoSideEffects(lectureId);
    }

    @Test
    void transferBeforeWindowRejectedWithNoWrites() {
        seedUsers();
        Long lectureId = createLecture(NOW.plus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(2)), 1);
        insertRegistration(lectureId, SENDER_ID);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, TARGET_USERNAME));

        assertEquals("REG_WINDOW_CLOSED", ex.getCode());
        assertNoSideEffects(lectureId);
    }

    @Test
    void transferWhenSenderNotRegisteredReturnsNotFound() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 1);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, TARGET_USERNAME));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ?", lectureId));
    }

    @Test
    void transferToSelfRejected() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 1);
        insertRegistration(lectureId, SENDER_ID);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, "20260001"));

        assertEquals("INVALID_TRANSFER_TARGET", ex.getCode());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertNoSideEffects(lectureId);
    }

    @Test
    void transferToAlreadyRegisteredStudentRejected() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 2);
        insertRegistration(lectureId, SENDER_ID);
        insertRegistration(lectureId, TARGET_ID);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, TARGET_USERNAME));

        assertEquals("TARGET_ALREADY_REGISTERED", ex.getCode());
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(2, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ?", lectureId));
    }

    @Test
    void transferToWaitlistedStudentRejected() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 1);
        insertRegistration(lectureId, SENDER_ID);
        insertWaitlist(lectureId, TARGET_ID);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, TARGET_USERNAME));

        assertEquals("TARGET_WAITLISTED", ex.getCode());
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertNoSideEffects(lectureId);
    }

    @Test
    void transferToUnknownOrAdminTargetRejected() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 1);
        insertRegistration(lectureId, SENDER_ID);

        BizException unknown = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, "20269999"));
        assertEquals("TARGET_NOT_FOUND", unknown.getCode());
        assertEquals(HttpStatus.NOT_FOUND, unknown.getStatus());

        BizException admin = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, "admin"));
        assertEquals("TARGET_NOT_FOUND", admin.getCode());

        assertNoSideEffects(lectureId);
    }

    @Test
    void transferWithBlankUsernameRejected() {
        seedUsers();
        Long lectureId = createLecture(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)), 1);
        insertRegistration(lectureId, SENDER_ID);

        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(lectureId, SENDER_ID, "  "));

        assertEquals("VALIDATION_ERROR", ex.getCode());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertNoSideEffects(lectureId);
    }

    @Test
    void transferNonexistentLectureReturnsNotFound() {
        BizException ex = assertThrows(BizException.class,
                () -> lectureService.transferRegistration(999L, SENDER_ID, TARGET_USERNAME));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }

    private void seedUsers() {
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) "
                + "VALUES (?, ?, 'hash', ?, ?)", 1L, "admin", "助教", "admin");
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) "
                + "VALUES (?, ?, 'hash', ?, ?)", SENDER_ID, "20260001", "学生一", "student");
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) "
                + "VALUES (?, ?, 'hash', ?, ?)", TARGET_ID, TARGET_USERNAME, "学生二", "student");
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) "
                + "VALUES (?, ?, 'hash', ?, ?)", 4L, "20260003", "学生三", "student");
    }

    private Long createLecture(Instant regOpenAt, Instant regDeadline, int capacity) {
        Lecture lecture = new Lecture();
        lecture.setTitle("数据库原理");
        lecture.setStartAt(NOW.plus(Duration.ofHours(4)));
        lecture.setEndAt(NOW.plus(Duration.ofHours(6)));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(2)));
        lectureMapper.insert(lecture);
        assertNotNull(lecture.getId());
        return lecture.getId();
    }

    private void insertRegistration(Long lectureId, Long studentId) {
        String utc = UTC_TEXT.format(NOW.minus(Duration.ofMinutes(30)));
        jdbcTemplate.update("INSERT INTO `registration` "
                        + "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) "
                        + "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private void insertWaitlist(Long lectureId, Long studentId) {
        String utc = UTC_TEXT.format(NOW.minus(Duration.ofMinutes(20)));
        jdbcTemplate.update("INSERT INTO `waitlist_entry` "
                        + "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) "
                        + "VALUES (?, ?, 'normal', ?, ?)",
                lectureId, studentId, utc, utc);
    }

    private String notificationText(Long userId) {
        return jdbcTemplate.queryForObject(
                "SELECT text FROM notification WHERE user_id = ?", String.class, userId);
    }

    private void assertNoSideEffects(Long lectureId) {
        assertEquals(1, count("SELECT COUNT(*) FROM registration WHERE lecture_id = ?", lectureId));
        assertEquals(0, count("SELECT COUNT(*) FROM notification"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_log WHERE lecture_id = ?", lectureId));
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
