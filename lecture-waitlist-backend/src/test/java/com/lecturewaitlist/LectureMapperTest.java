package com.lecturewaitlist;

import com.lecturewaitlist.domain.AdminLectureOverviewRow;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.mapper.LectureMapper;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LectureMapper SQL/列映射切片测试（H2 MySQL 兼容模式，不连真实 MySQL）。
 * 验证 insert 写对各列（含 DATETIME→UTC Instant 回读）且 useGeneratedKeys 回填 id。
 */
@MybatisTest(properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(LectureMapperTest.DataSourceConfig.class)
@Sql(scripts = "/lecturemapper-schema.sql")
class LectureMapperTest {

    private static final long STUDENT_ID = 42L;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @Test
    void insertMapsAllColumnsAndBackfillsId() {
        Lecture lecture = new Lecture();
        lecture.setTitle("数据库原理");
        lecture.setStartAt(Instant.parse("2026-12-05T08:00:00Z"));
        lecture.setEndAt(Instant.parse("2026-12-05T10:00:00Z"));
        lecture.setCapacity(120);
        lecture.setRegOpenAt(Instant.parse("2026-12-01T08:00:00Z"));
        lecture.setRegDeadline(Instant.parse("2026-12-05T07:30:00Z"));
        lecture.setLocation("一教 101");
        lecture.setSpeaker("张三");
        lecture.setType("讲座");
        lecture.setCreatedAt(Instant.parse("2026-11-30T09:00:00Z"));

        int rows = lectureMapper.insert(lecture);

        assertEquals(1, rows);
        assertNotNull(lecture.getId());
        assertTrue(lecture.getId() > 0);

        JdbcTemplate jdbc = jdbc();
        assertEquals("数据库原理", jdbc.queryForObject("SELECT title FROM lecture WHERE id = ?", String.class, lecture.getId()));
        assertEquals(Instant.parse("2026-12-05T08:00:00Z"), ts(jdbc, "start_at", lecture.getId()));
        assertEquals(Instant.parse("2026-12-05T10:00:00Z"), ts(jdbc, "end_at", lecture.getId()));
        assertEquals(120, jdbc.queryForObject("SELECT capacity FROM lecture WHERE id = ?", Integer.class, lecture.getId()));
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), ts(jdbc, "reg_open_at", lecture.getId()));
        assertEquals(Instant.parse("2026-12-05T07:30:00Z"), ts(jdbc, "reg_deadline", lecture.getId()));
        assertEquals("一教 101", jdbc.queryForObject("SELECT location FROM lecture WHERE id = ?", String.class, lecture.getId()));
        assertEquals("张三", jdbc.queryForObject("SELECT speaker FROM lecture WHERE id = ?", String.class, lecture.getId()));
        assertEquals("讲座", jdbc.queryForObject("SELECT `type` FROM lecture WHERE id = ?", String.class, lecture.getId()));
        assertEquals(Instant.parse("2026-11-30T09:00:00Z"), ts(jdbc, "created_at", lecture.getId()));
    }

    @Test
    void insertStoresNullForOptionalColumns() {
        Lecture lecture = new Lecture();
        lecture.setTitle("编译原理");
        lecture.setStartAt(Instant.parse("2026-12-06T08:00:00Z"));
        lecture.setEndAt(Instant.parse("2026-12-06T10:00:00Z"));
        lecture.setCapacity(80);
        lecture.setRegOpenAt(null);
        lecture.setRegDeadline(Instant.parse("2026-12-06T07:30:00Z"));
        lecture.setLocation(null);
        lecture.setSpeaker(null);
        lecture.setType(null);
        lecture.setCreatedAt(Instant.parse("2026-11-30T09:00:00Z"));

        int rows = lectureMapper.insert(lecture);

        assertEquals(1, rows);
        assertNotNull(lecture.getId());

        JdbcTemplate jdbc = jdbc();
        assertNull(jdbc.queryForObject("SELECT reg_open_at FROM lecture WHERE id = ?", Timestamp.class, lecture.getId()));
        assertNull(jdbc.queryForObject("SELECT location FROM lecture WHERE id = ?", String.class, lecture.getId()));
        assertNull(jdbc.queryForObject("SELECT speaker FROM lecture WHERE id = ?", String.class, lecture.getId()));
        assertNull(jdbc.queryForObject("SELECT `type` FROM lecture WHERE id = ?", String.class, lecture.getId()));
    }

    @Test
    void findByIdReturnsLectureOrNull() {
        Lecture lecture = lecture("数据库原理", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        lectureMapper.insert(lecture);

        Lecture found = lectureMapper.findById(lecture.getId());

        assertNotNull(found);
        assertEquals(lecture.getId(), found.getId());
        assertEquals("数据库原理", found.getTitle());
        assertEquals(10, found.getCapacity());
        assertNull(lectureMapper.findById(999L));
    }

    @Test
    void findNotEndedWithRemainingDerivesRemainingFromCount() {
        Lecture lecture = lecture("数据库原理", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        lectureMapper.insert(lecture);
        insertRegistration(lecture.getId(), 1L);
        insertRegistration(lecture.getId(), 2L);
        insertRegistration(lecture.getId(), 3L);

        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertEquals(1, items.size());
        LectureListItem item = items.get(0);
        assertEquals(lecture.getId(), item.getId());
        assertEquals(7, item.getRemaining());
        assertNull(item.getStatus());
    }

    @Test
    void findNotEndedWithRemainingLeftJoinKeepsLectureWithNoRegistrations() {
        Lecture lecture = lecture("编译原理", "2026-12-06T08:00:00Z", "2026-12-06T10:00:00Z", 50);
        lectureMapper.insert(lecture);

        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertEquals(1, items.size());
        assertEquals(50, items.get(0).getRemaining());
        assertFalse(items.get(0).isRegistered());
    }

    @Test
    void findNotEndedWithRemainingDerivesRegisteredForCurrentStudent() {
        Lecture lecture = lecture("数据库原理", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        lectureMapper.insert(lecture);
        insertRegistration(lecture.getId(), 1L);
        insertRegistration(lecture.getId(), 2L);

        List<LectureListItem> registered = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), 2L);
        assertEquals(1, registered.size());
        assertTrue(registered.get(0).isRegistered());

        List<LectureListItem> notRegistered = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), 99L);
        assertEquals(1, notRegistered.size());
        assertFalse(notRegistered.get(0).isRegistered());
    }

    @Test
    void findNotEndedWithRemainingScopesRegisteredPerLecture() {
        Lecture a = lecture("数据库原理", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        Lecture b = lecture("编译原理", "2026-12-06T08:00:00Z", "2026-12-06T10:00:00Z", 10);
        lectureMapper.insert(a);
        lectureMapper.insert(b);
        insertRegistration(a.getId(), 1L);
        insertRegistration(a.getId(), 2L);
        insertRegistration(b.getId(), 1L);

        // 当前学生 2L 只报名了讲座 a；registered 必须按 GROUP BY 的每场讲座独立派生。
        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), 2L);

        assertEquals(2, items.size());
        assertEquals(a.getId(), items.get(0).getId());
        assertTrue(items.get(0).isRegistered());
        assertEquals(b.getId(), items.get(1).getId());
        assertFalse(items.get(1).isRegistered());
    }

    @Test
    void findNotEndedWithRemainingFullLectureHasZeroRemaining() {
        Lecture lecture = lecture("满员讲座", "2026-12-07T08:00:00Z", "2026-12-07T10:00:00Z", 3);
        lectureMapper.insert(lecture);
        insertRegistration(lecture.getId(), 1L);
        insertRegistration(lecture.getId(), 2L);
        insertRegistration(lecture.getId(), 3L);

        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertEquals(1, items.size());
        assertEquals(0, items.get(0).getRemaining());
    }

    @Test
    void findNotEndedWithRemainingDerivesWaitlistedForCurrentStudent() {
        Lecture lecture = lecture("数据库原理", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        lectureMapper.insert(lecture);
        insertWaitlistEntry(lecture.getId(), 2L);
        insertWaitlistEntry(lecture.getId(), 3L);

        List<LectureListItem> waitlisted = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), 2L);
        assertEquals(1, waitlisted.size());
        assertTrue(waitlisted.get(0).isWaitlisted());

        List<LectureListItem> notWaitlisted = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), 99L);
        assertEquals(1, notWaitlisted.size());
        assertFalse(notWaitlisted.get(0).isWaitlisted());
    }

    @Test
    void findNotEndedWithRemainingDoesNotInflateRemainingByWaitlistRows() {
        // 标量子查询重构：waitlist_entry 行不参与 COUNT(registration)，余量不应被候补行放大/污染（避免笛卡尔积）。
        Lecture lecture = lecture("满员讲座", "2026-12-07T08:00:00Z", "2026-12-07T10:00:00Z", 3);
        lectureMapper.insert(lecture);
        insertRegistration(lecture.getId(), 1L);
        insertRegistration(lecture.getId(), 2L);
        insertRegistration(lecture.getId(), 3L);
        insertWaitlistEntry(lecture.getId(), 4L);
        insertWaitlistEntry(lecture.getId(), 5L);

        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertEquals(1, items.size());
        assertEquals(0, items.get(0).getRemaining());
        assertFalse(items.get(0).isWaitlisted());
    }

    @Test
    void findNotEndedWithRemainingScopesWaitlistedPerLecture() {
        Lecture a = lecture("数据库原理", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        Lecture b = lecture("编译原理", "2026-12-06T08:00:00Z", "2026-12-06T10:00:00Z", 10);
        lectureMapper.insert(a);
        lectureMapper.insert(b);
        insertWaitlistEntry(a.getId(), 2L);
        insertWaitlistEntry(b.getId(), 1L);

        // 当前学生 2L 只候补了讲座 a；waitlisted 必须按每场讲座独立派生。
        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(
                Instant.parse("2026-12-01T08:00:00Z"), 2L);

        assertEquals(2, items.size());
        assertEquals(a.getId(), items.get(0).getId());
        assertTrue(items.get(0).isWaitlisted());
        assertEquals(b.getId(), items.get(1).getId());
        assertFalse(items.get(1).isWaitlisted());
    }

    @Test
    void findNotEndedWithRemainingFiltersEndedLectures() {
        Lecture ended = lecture("已结束讲座", "2026-11-01T08:00:00Z", "2026-11-01T10:00:00Z", 10);
        Lecture future = lecture("未结束讲座", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        lectureMapper.insert(ended);
        lectureMapper.insert(future);

        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertEquals(1, items.size());
        assertEquals(future.getId(), items.get(0).getId());
    }

    @Test
    void findNotEndedWithRemainingExcludesLectureEndingExactlyAtNow() {
        Lecture boundary = lecture("边界讲座", "2026-11-01T08:00:00Z", "2026-12-01T08:00:00Z", 10);
        Lecture future = lecture("未结束讲座", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        lectureMapper.insert(boundary);
        lectureMapper.insert(future);

        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertEquals(1, items.size());
        assertEquals(future.getId(), items.get(0).getId());
    }

    @Test
    void findNotEndedWithRemainingReturnsEmptyWhenNoLectures() {
        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(Instant.parse("2026-12-01T08:00:00Z"), STUDENT_ID);

        assertTrue(items.isEmpty());
    }

    @Test
    void findExpiredWaitlistIdsReturnsExpiredWithWaitlistOrderedByDeadlineThenId() {
        Lecture expiredEarly = lectureWithDeadline("过期早", "2026-12-05T07:00:00Z");
        Lecture expiredLate = lectureWithDeadline("过期晚", "2026-12-05T08:00:00Z");
        Lecture expiredNoWaitlist = lectureWithDeadline("过期无候补", "2026-12-05T06:00:00Z");
        Lecture unexpired = lectureWithDeadline("未到期", "2026-12-06T07:30:00Z");
        lectureMapper.insert(expiredEarly);
        lectureMapper.insert(expiredLate);
        lectureMapper.insert(expiredNoWaitlist);
        lectureMapper.insert(unexpired);

        insertWaitlistEntry(expiredEarly.getId(), 1L);
        insertWaitlistEntry(expiredLate.getId(), 2L);
        insertWaitlistEntry(unexpired.getId(), 3L);

        List<Long> ids = lectureMapper.findExpiredWaitlistIds(Instant.parse("2026-12-06T00:00:00Z"), 20);

        // 按 reg_deadline 升序；无候补行/未到期的讲座被过滤。
        assertEquals(List.of(expiredEarly.getId(), expiredLate.getId()), ids);

        // LIMIT 生效：每轮最多处理 limit 场。
        assertEquals(List.of(expiredEarly.getId()),
                lectureMapper.findExpiredWaitlistIds(Instant.parse("2026-12-06T00:00:00Z"), 1));

        // 截止时刻相等不算过期（扫描条件为严格 reg_deadline < now）。
        assertTrue(lectureMapper.findExpiredWaitlistIds(
                Instant.parse("2026-12-05T07:00:00Z"), 20).isEmpty());
    }

    @Test
    void findAllWithCountsReturnsAllLecturesWithDerivedCountsOrderedByStartDescThenIdDesc() {
        // 起止时间交错，且含已结束讲座：total 必须全部返回，不受 end_at > now 过滤。
        Lecture ended = lecture("已结束讲座", "2026-11-01T08:00:00Z", "2026-11-01T10:00:00Z", 10);
        Lecture earliest = lecture("最早未开始", "2026-12-05T08:00:00Z", "2026-12-05T10:00:00Z", 10);
        Lecture latest = lecture("最晚未开始", "2026-12-06T08:00:00Z", "2026-12-06T10:00:00Z", 10);
        Lecture sameStart = lecture("同一开始时间", "2026-12-06T08:00:00Z", "2026-12-06T09:00:00Z", 10);
        lectureMapper.insert(ended);
        lectureMapper.insert(earliest);
        lectureMapper.insert(latest);
        lectureMapper.insert(sameStart);

        insertRegistration(latest.getId(), 1L);
        insertRegistration(latest.getId(), 2L);
        insertWaitlistEntry(latest.getId(), 3L);
        insertWaitlistEntry(latest.getId(), 4L);
        insertWaitlistEntry(latest.getId(), 5L);

        List<AdminLectureOverviewRow> rows = lectureMapper.findAllWithCounts();

        // start_at DESC；开始时间相同按 id DESC（later insert 的 id 更大）。
        assertEquals(
                List.of(sameStart.getId(), latest.getId(), earliest.getId(), ended.getId()),
                rows.stream().map(AdminLectureOverviewRow::getId).toList());

        AdminLectureOverviewRow withCounts = rows.get(1);
        assertEquals("最晚未开始", withCounts.getTitle());
        assertEquals(Instant.parse("2026-12-06T08:00:00Z"), withCounts.getStartAt());
        assertEquals(Instant.parse("2026-12-06T10:00:00Z"), withCounts.getEndAt());
        assertEquals(10, withCounts.getCapacity());
        assertEquals(2, withCounts.getRegisteredCount());
        assertEquals(3, withCounts.getWaitlistedCount());

        AdminLectureOverviewRow noCounts = rows.get(3);
        assertEquals(0, noCounts.getRegisteredCount());
        assertEquals(0, noCounts.getWaitlistedCount());
    }

    @Test
    void findAllWithCountsReturnsEmptyWhenNoLectures() {
        assertTrue(lectureMapper.findAllWithCounts().isEmpty());
    }

    private Lecture lectureWithDeadline(String title, String regDeadline) {
        Lecture lecture = new Lecture();
        lecture.setTitle(title);
        lecture.setStartAt(Instant.parse("2026-12-07T08:00:00Z"));
        lecture.setEndAt(Instant.parse("2026-12-07T10:00:00Z"));
        lecture.setCapacity(10);
        lecture.setRegOpenAt(Instant.parse("2026-11-30T09:00:00Z"));
        lecture.setRegDeadline(Instant.parse(regDeadline));
        lecture.setCreatedAt(Instant.parse("2026-11-30T09:00:00Z"));
        return lecture;
    }

    private Lecture lecture(String title, String startAt, String endAt, int capacity) {
        Lecture lecture = new Lecture();
        lecture.setTitle(title);
        lecture.setStartAt(Instant.parse(startAt));
        lecture.setEndAt(Instant.parse(endAt));
        lecture.setCapacity(capacity);
        lecture.setRegOpenAt(Instant.parse("2026-11-30T09:00:00Z"));
        lecture.setRegDeadline(Instant.parse("2026-12-05T07:30:00Z"));
        lecture.setCreatedAt(Instant.parse("2026-11-30T09:00:00Z"));
        return lecture;
    }

    private void insertRegistration(Long lectureId, Long studentId) {
        JdbcTemplate jdbc = jdbc();
        jdbc.update("INSERT INTO `registration` " +
                        "(`lecture_id`, `student_id`, `source`, `registered_at`, `first_entered_at`) " +
                        "VALUES (?, ?, 'direct', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                lectureId, studentId);
    }

    private void insertWaitlistEntry(Long lectureId, Long studentId) {
        JdbcTemplate jdbc = jdbc();
        jdbc.update("INSERT INTO `waitlist_entry` " +
                        "(`lecture_id`, `student_id`, `cohort`, `sort_ts`, `joined_at`) " +
                        "VALUES (?, ?, 'normal', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                lectureId, studentId);
    }

    private Instant ts(JdbcTemplate jdbc, String column, Long id) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        return jdbc.queryForObject("SELECT " + column + " FROM lecture WHERE id = ?",
                (rs, rowNum) -> {
                    Timestamp timestamp = rs.getTimestamp(column, utc);
                    return timestamp == null ? null : timestamp.toInstant();
                },
                id);
    }

    @TestConfiguration
    static class DataSourceConfig {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName("org.h2.Driver");
            dataSource.setUrl("jdbc:h2:mem:lecturemappertest;MODE=MySQL;DB_CLOSE_DELAY=-1");
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
