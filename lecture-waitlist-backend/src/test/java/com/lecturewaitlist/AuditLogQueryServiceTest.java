package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.domain.AuditLogPage;
import com.lecturewaitlist.domain.AuditLogView;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.service.AuditLogQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 3-3 关键操作日志查询服务测试（真实 Mapper + H2 MODE=MySQL，非 Mockito）。
 * 覆盖：首页无 cursor、带 cursor 续页、末页 nextCursor=null、limit 夹取 [1,200]、
 * 讲座/动作筛选与未知动作空页、讲座不存在 404、操作人缺失/system 时字段为 null。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:auditlogqueryservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = {"/cancelpromotion-schema.sql", "/usermapper-schema.sql"})
class AuditLogQueryServiceTest {

    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");

    @Autowired
    private AuditLogQueryService auditLogQueryService;

    @Autowired
    private AuditLogMapper auditLogMapper;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Test
    void firstPageReturnsMostRecentLimitWithNextCursor() {
        Long lectureId = createLecture();
        insertAudit(lectureId, 2L, "user", "join", T1);
        insertAudit(lectureId, 2L, "user", "register", T1);
        Long newest = insertAudit(lectureId, 2L, "user", "cancel", T1);

        AuditLogPage page = auditLogQueryService.list(null, null, null, 2);

        assertEquals(2, page.items().size());
        assertEquals(newest, page.items().get(0).id());
        assertEquals("cancel", page.items().get(0).action());
        assertEquals(newest - 1, page.items().get(1).id());
        assertEquals(newest - 1, page.nextCursor());
    }

    @Test
    void cursorReturnsOnlyOlderRowsAndNullWhenLastPage() {
        Long lectureId = createLecture();
        insertAudit(lectureId, 2L, "user", "join", T1);
        Long second = insertAudit(lectureId, 2L, "user", "register", T1);
        Long third = insertAudit(lectureId, 2L, "user", "cancel", T1);

        AuditLogPage page = auditLogQueryService.list(null, null, third, 10);

        assertEquals(List.of(second, second - 1),
                page.items().stream().map(AuditLogView::id).toList());
        assertNull(page.nextCursor());
    }

    @Test
    void limitIsClampedToRange() {
        Long lectureId = createLecture();
        insertAudit(lectureId, 2L, "user", "join", T1);
        insertAudit(lectureId, 2L, "user", "join", T1);
        insertAudit(lectureId, 2L, "user", "join", T1);

        // 0 → 夹取为 1。
        assertEquals(1, auditLogQueryService.list(null, null, null, 0).items().size());

        // 500 → 不超过 200（此处只有 3 行，应全部返回）。
        assertEquals(3, auditLogQueryService.list(null, null, null, 500).items().size());
    }

    @Test
    void upperLimitIsCappedAt200() {
        Long lectureId = createLecture();
        for (int i = 0; i < 205; i++) {
            insertAudit(lectureId, 2L, "user", "join", T1);
        }

        AuditLogPage page = auditLogQueryService.list(null, null, null, 500);

        assertEquals(200, page.items().size());
        assertEquals(page.items().get(199).id(), page.nextCursor());
    }

    @Test
    void filtersByLectureAndActionAndUnknownActionReturnsEmpty() {
        Long first = createLecture();
        Long second = createLecture();
        insertAudit(first, 2L, "user", "join", T1);
        insertAudit(first, 2L, "user", "register", T1);
        insertAudit(second, 2L, "user", "join", T1);

        assertEquals(List.of("register", "join"), auditLogQueryService
                .list(first, null, null, 100).items().stream().map(AuditLogView::action).toList());
        assertEquals(2, auditLogQueryService.list(null, "join", null, 100).items().size());
        assertEquals(0, auditLogQueryService.list(null, "unknown", null, 100).items().size());
        assertEquals(3, auditLogQueryService.list(null, "  ", null, 100).items().size());
    }

    @Test
    void nonexistentLectureReturns404() {
        BizException ex = assertThrows(BizException.class,
                () -> auditLogQueryService.list(999L, null, null, 100));

        assertEquals("NOT_FOUND", ex.getCode());
    }

    @Test
    void missingOrSystemActorYieldsNullActorFields() {
        Long lectureId = createLecture();
        AuditLog system = newAudit(lectureId, null, "system", "promote");
        auditLogMapper.insert(system);
        AuditLog unknownUser = newAudit(lectureId, 999L, "user", "join");
        auditLogMapper.insert(unknownUser);

        AuditLogPage page = auditLogQueryService.list(lectureId, null, null, 100);

        AuditLogView systemView = page.items().stream()
                .filter(v -> v.action().equals("promote")).findFirst().orElseThrow();
        assertEquals("system", systemView.actorType());
        assertNull(systemView.actorId());
        assertNull(systemView.actorUsername());
        assertNull(systemView.actorName());

        AuditLogView userView = page.items().stream()
                .filter(v -> v.action().equals("join")).findFirst().orElseThrow();
        assertEquals(999L, userView.actorId());
        assertNull(userView.actorUsername());
        assertNull(userView.actorName());
    }

    @Test
    void enrichesActorAndLectureTitles() {
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) " +
                "VALUES (1, 'admin', 'hash', '助教', 'admin')");
        Long lectureId = createLecture();
        AuditLog audit = newAudit(lectureId, 1L, "user", "publish");
        audit.setAfter("{\"title\":\"满员讲座\"}");
        audit.setSeq(1);
        audit.setCohort("front");
        audit.setSortTs(T1.minusSeconds(60));
        auditLogMapper.insert(audit);

        AuditLogView view = auditLogQueryService.list(lectureId, "publish", null, 100)
                .items().get(0);

        assertEquals("满员讲座", view.lectureTitle());
        assertEquals("admin", view.actorUsername());
        assertEquals("助教", view.actorName());
        assertEquals("{\"title\":\"满员讲座\"}", view.after());
        assertNull(view.before());
        assertEquals(1, view.seq());
        assertEquals("front", view.cohort());
        assertEquals(T1.minusSeconds(60), view.sortTs());
        assertEquals(T1, view.createdAt());
    }

    private Long createLecture() {
        Instant now = clock.instant();
        Lecture lecture = new Lecture();
        lecture.setTitle("满员讲座");
        lecture.setStartAt(now.plus(Duration.ofHours(4)));
        lecture.setEndAt(now.plus(Duration.ofHours(6)));
        lecture.setCapacity(10);
        lecture.setRegOpenAt(now.minus(Duration.ofHours(1)));
        lecture.setRegDeadline(now.plus(Duration.ofHours(1)));
        lecture.setCreatedAt(now);
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private Long insertAudit(Long lectureId, Long actorId, String actorType, String action, Instant createdAt) {
        AuditLog audit = newAudit(lectureId, actorId, actorType, action);
        audit.setCreatedAt(createdAt);
        auditLogMapper.insert(audit);
        return audit.getId();
    }

    private AuditLog newAudit(Long lectureId, Long actorId, String actorType, String action) {
        AuditLog audit = new AuditLog();
        audit.setActorId(actorId);
        audit.setActorType(actorType);
        audit.setLectureId(lectureId);
        audit.setAction(action);
        audit.setCreatedAt(T1);
        return audit;
    }
}
