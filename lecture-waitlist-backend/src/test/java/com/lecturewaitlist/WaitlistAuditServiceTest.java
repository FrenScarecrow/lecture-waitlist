package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.WaitlistOrderEntry;
import com.lecturewaitlist.domain.WaitlistOrderView;
import com.lecturewaitlist.mapper.LectureMapper;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2-5 候补顺序审计回放集成测试（真实 mappers + H2 MODE=MySQL）。
 * 直接插 {@code audit_log} 行控制 {@code created_at}，覆盖 I/O 矩阵：
 * 当前顺序、过去时点、leave/clear/promote 消费、重新加入新生命周期、无事件、讲座不存在、未知 action 忽略、
 * 被移除行不在队列时忽略、用户缺失字段为 null、sortTs/joinedAt 取 join 事件而非审计列。
 * 规则 19：固定 {@link Clock}，{@code at} 缺省时取当前时刻。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:waitlistauditservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = {"/cancelpromotion-schema.sql", "/usermapper-schema.sql"})
@Import(WaitlistAuditServiceTest.FixedClockConfig.class)
class WaitlistAuditServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final Instant T3 = Instant.parse("2026-12-01T07:20:00Z");
    private static final DateTimeFormatter UTC_TEXT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    @Autowired
    private WaitlistAuditService waitlistAuditService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void reconstructsCurrentOrderByCohortThenSortTsThenRowId() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");
        insertUser(103L, "20260103", "学生三");

        // 故意乱序写入：front 事件最晚、normal 事件顺序也乱；回放后按 (cohort, sort_ts, 行 id) 重排。
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1.plusSeconds(1));
        insertJoin(lectureId, 1002L, 102L, "normal", T2, T2.plusSeconds(1));
        insertJoin(lectureId, 1003L, 103L, "front", T3, T3.plusSeconds(1));

        WaitlistOrderView view = waitlistAuditService.reconstruct(lectureId, null);

        assertEquals(lectureId, view.lectureId());
        assertEquals(NOW, view.at(), "at 缺省应取注入 Clock 的当前时刻");
        assertEquals(List.of(
                new WaitlistOrderEntry(1, 103L, "20260103", "学生三", "front", T3, T3),
                new WaitlistOrderEntry(2, 101L, "20260101", "学生一", "normal", T1, T1),
                new WaitlistOrderEntry(3, 102L, "20260102", "学生二", "normal", T2, T2)
        ), view.entries());
    }

    @Test
    void specifiedPastTimeOnlyReplaysEventsUpToThatInstant() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);
        insertJoin(lectureId, 1002L, 102L, "normal", T2, T2);

        // 恰在第二个 join 的 created_at：包含该事件（created_at <= at）。
        WaitlistOrderView atSecondJoin = waitlistAuditService.reconstruct(lectureId, T2);
        assertEquals(2, atSecondJoin.entries().size());
        assertEquals(102L, atSecondJoin.entries().get(1).studentId());

        // 早于第一个 join：空队列。
        WaitlistOrderView beforeAll = waitlistAuditService.reconstruct(lectureId, T1.minusSeconds(1));
        assertTrue(beforeAll.entries().isEmpty());
        assertEquals(T1.minusSeconds(1), beforeAll.at());

        // 两 join 之间：只有第一个。
        WaitlistOrderView between = waitlistAuditService.reconstruct(lectureId, T1.plusSeconds(30));
        assertEquals(1, between.entries().size());
        assertEquals(101L, between.entries().get(0).studentId());
    }

    @Test
    void leaveRemovesRowAndLaterRowsResequence() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);
        insertJoin(lectureId, 1002L, 102L, "normal", T2, T2);
        insertRemoval(lectureId, "leave", 1001L, T3);

        assertEquals(List.of(
                new WaitlistOrderEntry(1, 102L, "20260102", "学生二", "normal", T2, T2)
        ), waitlistAuditService.reconstruct(lectureId, null).entries());

        // 退出之前的时点仍还原原顺序（101 在前）。
        List<WaitlistOrderEntry> beforeLeave =
                waitlistAuditService.reconstruct(lectureId, T3.minusSeconds(1)).entries();
        assertEquals(List.of(101L, 102L), beforeLeave.stream().map(WaitlistOrderEntry::studentId).toList());
    }

    @Test
    void promoteAndClearConsumedRowsAreAbsent() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");
        insertUser(103L, "20260103", "学生三");
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);
        insertJoin(lectureId, 1002L, 102L, "normal", T2, T2);
        insertJoin(lectureId, 1003L, 103L, "normal", T3, T3);

        // promote 消费队首行 1001，clear 消费队尾行 1003：只剩 1002。
        insertRemoval(lectureId, "promote", 1001L, T3.plusSeconds(10));
        insertRemoval(lectureId, "clear", 1003L, T3.plusSeconds(20));

        assertEquals(List.of(
                new WaitlistOrderEntry(1, 102L, "20260102", "学生二", "normal", T2, T2)
        ), waitlistAuditService.reconstruct(lectureId, null).entries());
    }

    @Test
    void rejoinStartsNewLifecycleWithNewSortTsAndJoinedAt() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");

        // A 第一次加入（新生命周期前）、退出、再用新行 id/新 sort_ts 重新加入；B 在中间加入。
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);
        insertJoin(lectureId, 1002L, 102L, "normal", T1.plusSeconds(30), T1.plusSeconds(30));
        insertRemoval(lectureId, "leave", 1001L, T2);
        insertJoin(lectureId, 1003L, 101L, "normal", T3, T3);

        // 重新加入后按新 sort_ts 排到 B 之后（新生命周期），sortTs/joinedAt 取新 join 事件。
        assertEquals(List.of(
                new WaitlistOrderEntry(1, 102L, "20260102", "学生二", "normal", T1.plusSeconds(30), T1.plusSeconds(30)),
                new WaitlistOrderEntry(2, 101L, "20260101", "学生一", "normal", T3, T3)
        ), waitlistAuditService.reconstruct(lectureId, null).entries());

        // 退出后、重新加入前：只剩 B。
        assertEquals(List.of(102L), waitlistAuditService.reconstruct(lectureId, T2.plusSeconds(30)).entries()
                .stream().map(WaitlistOrderEntry::studentId).toList());
    }

    @Test
    void noEventsReturnsEmptyList() {
        Long lectureId = createLecture();

        WaitlistOrderView view = waitlistAuditService.reconstruct(lectureId, NOW);

        assertTrue(view.entries().isEmpty());
    }

    @Test
    void nonexistentLectureReturns404NotFound() {
        BizException ex = assertThrows(BizException.class,
                () -> waitlistAuditService.reconstruct(999L, NOW));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(404, ex.getStatus().value());
    }

    @Test
    void unknownActionsAndRemovalsOfAbsentRowsAreIgnored() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);
        // cancel 的 before 是报名行快照，不属于候补回放；未知 action 一律忽略。
        insertAudit(lectureId, 101L, "user", "cancel", 1, null, null,
                "{\"id\":77,\"lectureId\":" + lectureId + ",\"studentId\":101,\"source\":\"direct\"}",
                null, T2);
        // 移除不存在的行 id：幂等忽略。
        insertRemoval(lectureId, "leave", 9999L, T3);

        assertEquals(List.of(101L), waitlistAuditService.reconstruct(lectureId, null).entries()
                .stream().map(WaitlistOrderEntry::studentId).toList());
    }

    @Test
    void missingUserYieldsNullUsernameAndNameWithoutAffectingOrder() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);
        insertJoin(lectureId, 1002L, 999L, "normal", T2, T2);

        List<WaitlistOrderEntry> entries = waitlistAuditService.reconstruct(lectureId, null).entries();

        assertEquals(2, entries.size());
        assertEquals("20260101", entries.get(0).username());
        assertEquals("学生一", entries.get(0).name());
        assertEquals(999L, entries.get(1).studentId());
        assertNull(entries.get(1).username());
        assertNull(entries.get(1).name());
    }

    @Test
    void entryTimestampsComeFromJoinEventNotAuditColumns() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");

        // A 的审计列 sort_ts 故意写成 T1，但 after 快照 sortTs=T3：回放必须取 join 事件的 after 值。
        insertAudit(lectureId, 101L, "user", "join", 1, "normal", T1,
                null, joinAfter(lectureId, 1001L, 101L, "normal", T3), T1.plusSeconds(1));
        insertJoin(lectureId, 1002L, 102L, "normal", T2, T2);

        List<WaitlistOrderEntry> entries = waitlistAuditService.reconstruct(lectureId, null).entries();

        assertEquals(List.of(102L, 101L), entries.stream().map(WaitlistOrderEntry::studentId).toList(),
                "按 after.sortTs 排序：B(T2) 先于 A(T3)，而非审计列 T1");
        assertEquals(T3, entries.get(1).sortTs());
        assertEquals(T3, entries.get(1).joinedAt());
    }

    @Test
    void malformedAuditJsonIsIgnoredInsteadOfFailingReplay() {
        Long lectureId = createLecture();
        insertUser(102L, "20260102", "学生二");

        // 坏 JSON 的 join/leave 均按无效事件忽略：合法 join 仍能正常回放，不抛未受检异常。
        insertAudit(lectureId, 101L, "user", "join", 1, "normal", T1, null, "{not-json", T1);
        insertJoin(lectureId, 1002L, 102L, "normal", T2, T2);
        insertAudit(lectureId, null, "system", "leave", null, null, null, "{bad-json", null, T3);

        assertEquals(List.of(102L), waitlistAuditService.reconstruct(lectureId, null).entries()
                .stream().map(WaitlistOrderEntry::studentId).toList());
    }

    @Test
    void joinEventWithoutRowIdIsIgnored() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");

        // after 缺 id：无法作为生命周期键配对，按无效事件忽略。
        insertAudit(lectureId, 101L, "user", "join", 1, "normal", T1, null,
                "{\"studentId\":101,\"cohort\":\"normal\",\"sortTs\":\"" + T1 + "\",\"joinedAt\":\"" + T1 + "\"}",
                T1);

        assertTrue(waitlistAuditService.reconstruct(lectureId, null).entries().isEmpty());
    }

    @Test
    void joinRowWithNullStudentIdDoesNotThrowAndYieldsNullUserFields() {
        Long lectureId = createLecture();

        // after 缺 studentId 且 actor_id 也为 null：行仍可回放，但用户字段为 null，不得在 users.get(null) 处 NPE。
        insertAudit(lectureId, null, "user", "join", 1, "normal", T1, null,
                "{\"id\":1001,\"cohort\":\"normal\",\"sortTs\":\"" + T1 + "\",\"joinedAt\":\"" + T1 + "\"}",
                T1);

        List<WaitlistOrderEntry> entries = waitlistAuditService.reconstruct(lectureId, null).entries();

        assertEquals(1, entries.size());
        assertEquals(1, entries.get(0).seq());
        assertNull(entries.get(0).studentId());
        assertNull(entries.get(0).username());
        assertNull(entries.get(0).name());
    }

    @Test
    void resizeMovedRowsEnterFrontQueueAndPairWithLaterPromote() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");
        insertJoin(lectureId, 1001L, 101L, "normal", T1, T1);

        // 3-1 缩容：102 的报名行被移入 front 候补（waitlistEntryId=2001，sort_ts=first_entered_at）。
        Instant movedAt = T3.plusSeconds(5);
        String resizeAfter = "{\"capacity\":1,\"registeredCount\":2,\"waitlistedCount\":1,\"promotedCount\":0,"
                + "\"moved\":[{\"studentId\":102,\"registrationId\":555,\"waitlistEntryId\":2001,"
                + "\"sortTs\":\"" + T2 + "\",\"joinedAt\":\"" + movedAt + "\"}]}";
        insertAudit(lectureId, 1L, "user", "resize", null, null, null, null, resizeAfter, movedAt);

        // 移入者排在现有 normal 之前（front），内部按 first_entered_at 排序。
        List<WaitlistOrderEntry> entries = waitlistAuditService.reconstruct(lectureId, null).entries();
        assertEquals(List.of(
                new WaitlistOrderEntry(1, 102L, "20260102", "学生二", "front", T2, movedAt),
                new WaitlistOrderEntry(2, 101L, "20260101", "学生一", "normal", T1, T1)
        ), entries);

        // 后续该 front 行被补位消费：promote 的 before 行 id 与 relocated waitlistEntryId 配对。
        insertRemoval(lectureId, "promote", 2001L, movedAt.plusSeconds(10));
        assertEquals(List.of(101L), waitlistAuditService.reconstruct(lectureId, null).entries()
                .stream().map(WaitlistOrderEntry::studentId).toList());
    }

    private Long createLecture() {
        Lecture lecture = new Lecture();
        lecture.setTitle("讲座");
        lecture.setStartAt(NOW.plus(Duration.ofHours(4)));
        lecture.setEndAt(NOW.plus(Duration.ofHours(6)));
        lecture.setCapacity(1);
        lecture.setRegOpenAt(NOW.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(NOW.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(2)));
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertUser(Long id, String username, String name) {
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) " +
                        "VALUES (?, ?, 'hash', ?, 'student')",
                id, username, name);
    }

    private void insertJoin(Long lectureId, Long rowId, Long studentId, String cohort,
                            Instant sortTs, Instant createdAt) {
        insertAudit(lectureId, studentId, "user", "join", 1, cohort, sortTs, null,
                joinAfter(lectureId, rowId, studentId, cohort, sortTs), createdAt);
    }

    private void insertRemoval(Long lectureId, String action, Long rowId, Instant createdAt) {
        insertAudit(lectureId, null, "system", action, null, null, null,
                "{\"id\":" + rowId + ",\"lectureId\":" + lectureId + "}", null, createdAt);
    }

    private void insertAudit(Long lectureId, Long actorId, String actorType, String action, Integer seq,
                             String cohort, Instant sortTs, String before, String after, Instant createdAt) {
        jdbcTemplate.update("INSERT INTO `audit_log` " +
                        "(`actor_id`, `actor_type`, `lecture_id`, `action`, `seq`, `cohort`, `sort_ts`, " +
                        "`before`, `after`, `created_at`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                actorId, actorType, lectureId, action, seq, cohort,
                sortTs == null ? null : UTC_TEXT.format(sortTs), before, after, UTC_TEXT.format(createdAt));
    }

    private String joinAfter(Long lectureId, Long rowId, Long studentId, String cohort, Instant sortTs) {
        String ts = sortTs.toString();
        return "{\"id\":" + rowId + ",\"lectureId\":" + lectureId + ",\"studentId\":" + studentId
                + ",\"cohort\":\"" + cohort + "\",\"sortTs\":\"" + ts + "\",\"joinedAt\":\"" + ts + "\"}";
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
