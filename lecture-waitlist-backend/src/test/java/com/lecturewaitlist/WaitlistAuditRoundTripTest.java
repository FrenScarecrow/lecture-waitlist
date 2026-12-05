package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistOrderEntry;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.LectureService;
import com.lecturewaitlist.service.WaitlistAuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2-5 写路径↔回放往返测试：让真实服务写出审计 JSON，再原样喂给 {@link WaitlistAuditService} 回放。
 * 覆盖 join→leave、取消触发 promote、截止 clear 三条写路径的 {@code before.id}/{@code after} 配对，
 * 防止 {@code waitlistSnapshot} 键名或行 id 变化时静默破坏顺序还原；并验证 join 审计的 created_at 时点过滤。
 * 规则 19：固定 {@link Clock}。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:waitlistauditroundtrip;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = {"/cancelpromotion-schema.sql", "/usermapper-schema.sql"})
@Import(WaitlistAuditRoundTripTest.FixedClockConfig.class)
class WaitlistAuditRoundTripTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final DateTimeFormatter UTC_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    @Autowired
    private LectureService lectureService;

    @Autowired
    private WaitlistAuditService waitlistAuditService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Test
    void joinAndLeaveWrittenJsonRoundTripsThroughReplay() {
        Long lectureId = createFullLecture(NOW.plus(Duration.ofHours(1)));
        assertEquals(NOW, clock.instant());

        assertEquals(1, lectureService.joinWaitlist(lectureId, 101L));
        assertEquals(2, lectureService.joinWaitlist(lectureId, 102L));

        // 真实 join 审计的 after 行 id/字段可被回放还原为 A、B 顺序。
        assertEquals(List.of(101L, 102L), replayStudentIds(lectureId, null));

        // join 审计 created_at = 固定 NOW：早于 NOW 的时点不包含任何 join。
        assertTrue(waitlistAuditService.reconstruct(lectureId, NOW.minusSeconds(1)).entries().isEmpty());

        lectureService.leaveWaitlist(lectureId, 101L);

        // 真实 leave 审计的 before.id 能把 A 从回放队列移除。
        assertEquals(List.of(102L), replayStudentIds(lectureId, null));
    }

    @Test
    void promoteWrittenBeforeJsonRemovesPromotedWaitlistRow() {
        Long lectureId = createFullLecture(NOW.plus(Duration.ofHours(1)));
        lectureService.joinWaitlist(lectureId, 101L);
        lectureService.joinWaitlist(lectureId, 102L);

        // 取消唯一报名者触发真实补位：promote 审计 before=被消费候补行快照。
        lectureService.cancelRegistration(lectureId, 1L);

        assertEquals(List.of(102L), replayStudentIds(lectureId, null));
        assertEquals(1, count("SELECT COUNT(*) FROM `registration` " +
                "WHERE `lecture_id` = ? AND `student_id` = 101 AND `source` = 'promoted'", lectureId));
    }

    @Test
    void clearWrittenBeforeJsonRemovesAllWaitlistRowsFromReplay() {
        Long lectureId = createFullLecture(NOW.plus(Duration.ofHours(1)));
        lectureService.joinWaitlist(lectureId, 201L);
        lectureService.joinWaitlist(lectureId, 202L);
        assertEquals(List.of(201L, 202L), replayStudentIds(lectureId, null));

        // 先把截止时间推到过去（模拟到期），再走真实清空路径：clear 审计 before=真实候补行快照。
        jdbcTemplate.update("UPDATE `lecture` SET `reg_deadline` = ? WHERE `id` = ?",
                UTC_TEXT.format(NOW.minusSeconds(61)), lectureId);

        assertTrue(lectureService.clearExpiredWaitlist(lectureId));

        assertTrue(waitlistAuditService.reconstruct(lectureId, null).entries().isEmpty());
        assertEquals(2, count("SELECT COUNT(*) FROM `audit_log` " +
                "WHERE `lecture_id` = ? AND `action` = 'clear'", lectureId));
    }

    @Test
    void resizeShrinkWrittenMovedJsonRoundTripsThroughReplay() {
        Long lectureId = createFullLecture(NOW.plus(Duration.ofHours(1)));
        // 容量提到 2 并插入后报名者，为缩容制造 1 名超员。
        jdbcTemplate.update("UPDATE `lecture` SET `capacity` = 2 WHERE `id` = ?", lectureId);
        String later = UTC_TEXT.format(NOW.plusSeconds(60));
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, 2L, later, later);

        // 真实缩容 2→1：后报名者被移入 front 候补并写 resize 审计。
        lectureService.resizeCapacity(1L, lectureId, 1);

        Long realWaitlistId = jdbcTemplate.queryForObject(
                "SELECT `id` FROM `waitlist_entry` WHERE `lecture_id` = ? AND `student_id` = 2",
                Long.class, lectureId);
        String resizeAfter = jdbcTemplate.queryForObject(
                "SELECT `after` FROM `audit_log` WHERE `lecture_id` = ? AND `action` = 'resize'",
                String.class, lectureId);
        assertTrue(resizeAfter.contains("\"waitlistEntryId\":" + realWaitlistId),
                "moved.waitlistEntryId 必须是真实候补行 id");

        // 真实审计回放：移入行以同一行 id 出现在 front 队列。
        List<WaitlistOrderEntry> entries = waitlistAuditService.reconstruct(lectureId, null).entries();
        assertEquals(1, entries.size());
        assertEquals(2L, entries.get(0).studentId());
        assertEquals("front", entries.get(0).cohort());

        // 再真实扩容 1→2 触发补位：promote 审计 before.id 与该 moved 行 id 配对，回放队列移除。
        lectureService.resizeCapacity(1L, lectureId, 2);
        assertTrue(waitlistAuditService.reconstruct(lectureId, null).entries().isEmpty());
        assertEquals(1, count("SELECT COUNT(*) FROM `audit_log` " +
                "WHERE `lecture_id` = ? AND `action` = 'promote'", lectureId));
    }

    private Long createFullLecture(Instant regDeadline) {
        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(NOW.plus(Duration.ofHours(4)));
        lecture.setEndAt(NOW.plus(Duration.ofHours(6)));
        lecture.setCapacity(1);
        lecture.setRegOpenAt(NOW.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(regDeadline);
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(2)));
        lectureMapper.insert(lecture);
        Long lectureId = lecture.getId();

        String utc = UTC_TEXT.format(NOW);
        jdbcTemplate.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', ?, ?)",
                lectureId, 1L, utc, utc);
        return lectureId;
    }

    private List<Long> replayStudentIds(Long lectureId, Instant at) {
        return waitlistAuditService.reconstruct(lectureId, at).entries().stream()
                .map(WaitlistOrderEntry::studentId)
                .toList();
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
