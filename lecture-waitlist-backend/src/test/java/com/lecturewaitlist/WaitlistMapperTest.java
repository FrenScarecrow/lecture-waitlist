package com.lecturewaitlist;

import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.WaitlistMapper;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WaitlistMapper SQL/列映射切片测试（H2 MySQL 兼容模式，不连真实 MySQL）。
 * 验证 insert 写对各列（含 DATETIME→UTC Instant 回读）、countByLectureAndStudent 查重、
 * findSeqNumber 读时 ROW_NUMBER 顺序号（front 优先于 normal，normal 内部按 sort_ts 升序）、
 * deleteByLectureAndStudent 按 (lecture_id, student_id) 精确删除并返回影响行数（2-3 孤儿清理）、
 * findByLectureAndStudent 取单行快照、findByLectureOrdered 同口径排序、deleteByLecture 整场删除（2-4 退出/清空）。
 */
@MybatisTest(properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(WaitlistMapperTest.DataSourceConfig.class)
@Sql(scripts = "/waitlistmapper-schema.sql")
class WaitlistMapperTest {

    @Autowired
    private WaitlistMapper waitlistMapper;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @Test
    void insertMapsAllColumnsAndBackfillsId() {
        WaitlistEntry entry = entry(7L, 2L, "normal",
                Instant.parse("2026-12-01T08:00:00Z"), Instant.parse("2026-12-01T08:00:00Z"));

        int rows = waitlistMapper.insert(entry);

        assertEquals(1, rows);
        assertNotNull(entry.getId());
        assertTrue(entry.getId() > 0);

        JdbcTemplate jdbc = jdbc();
        assertEquals(7L, jdbc.queryForObject("SELECT lecture_id FROM waitlist_entry WHERE id = ?", Long.class, entry.getId()));
        assertEquals(2L, jdbc.queryForObject("SELECT student_id FROM waitlist_entry WHERE id = ?", Long.class, entry.getId()));
        assertEquals("normal", jdbc.queryForObject("SELECT cohort FROM waitlist_entry WHERE id = ?", String.class, entry.getId()));
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), ts(jdbc, "sort_ts", entry.getId()));
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), ts(jdbc, "joined_at", entry.getId()));
    }

    @Test
    void countByLectureAndStudentCountsExactMatch() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(1L, 102L, "normal", "2026-12-01T08:01:00Z");
        insertWaitlistEntry(2L, 101L, "normal", "2026-12-01T08:02:00Z");

        assertEquals(1, waitlistMapper.countByLectureAndStudent(1L, 101L));
        assertEquals(1, waitlistMapper.countByLectureAndStudent(2L, 101L));
        assertEquals(0, waitlistMapper.countByLectureAndStudent(1L, 999L));
        assertEquals(0, waitlistMapper.countByLectureAndStudent(3L, 101L));
    }

    @Test
    void findSeqNumberRanksFrontBeforeNormalThenSortTs() {
        // front 优先于 normal（数值优先级 0），normal 内部按 sort_ts 升序。
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:03:00Z");
        insertWaitlistEntry(1L, 102L, "front", "2026-12-01T09:00:00Z"); // front 即使 sort_ts 最晚也排第一
        insertWaitlistEntry(1L, 103L, "normal", "2026-12-01T08:01:00Z");
        insertWaitlistEntry(2L, 201L, "normal", "2026-12-01T08:00:00Z"); // 其他讲座不参与排名

        assertEquals(1, waitlistMapper.findSeqNumber(1L, 102L));
        assertEquals(2, waitlistMapper.findSeqNumber(1L, 103L));
        assertEquals(3, waitlistMapper.findSeqNumber(1L, 101L));
        assertEquals(1, waitlistMapper.findSeqNumber(2L, 201L));
        assertNull(waitlistMapper.findSeqNumber(1L, 999L));
    }

    @Test
    void findSeqNumberBreaksSortTsTiesById() {
        // 并发加入可能落在同一时间值：sort_ts 相同时按 id（插入序）兜底，front 仍优先。
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(1L, 102L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(1L, 103L, "front", "2026-12-01T08:00:00Z");

        assertEquals(1, waitlistMapper.findSeqNumber(1L, 103L));
        assertEquals(2, waitlistMapper.findSeqNumber(1L, 101L));
        assertEquals(3, waitlistMapper.findSeqNumber(1L, 102L));
    }

    @Test
    void selectHeadForUpdateOrdersFrontBeforeNormalThenBySortTs() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(1L, 102L, "front", "2026-12-01T09:00:00Z"); // front 即使 sort_ts 最晚也排第一
        insertWaitlistEntry(1L, 103L, "normal", "2026-12-01T07:00:00Z");

        WaitlistEntry head = waitlistMapper.selectHeadForUpdate(1L);

        assertNotNull(head);
        assertEquals(102L, head.getStudentId());
        assertEquals("front", head.getCohort());

        // 消费队首后，下一个队首是 sort_ts 最早的 normal。
        waitlistMapper.deleteByIdAndLecture(head.getId(), 1L);
        assertEquals(103L, waitlistMapper.selectHeadForUpdate(1L).getStudentId());
        assertNull(waitlistMapper.selectHeadForUpdate(999L));
    }

    @Test
    void selectHeadForUpdateBreaksSortTsTiesById() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z"); // id 小，先插入
        insertWaitlistEntry(1L, 102L, "normal", "2026-12-01T08:00:00Z");

        assertEquals(101L, waitlistMapper.selectHeadForUpdate(1L).getStudentId());
    }

    @Test
    void deleteByIdAndLectureReturnsAffectedRowsAndRequiresLectureMatch() {
        WaitlistEntry entry = entry(1L, 101L, "normal",
                Instant.parse("2026-12-01T08:00:00Z"), Instant.parse("2026-12-01T08:00:00Z"));
        waitlistMapper.insert(entry);

        // 错 lecture_id 不消费任何行。
        assertEquals(0, waitlistMapper.deleteByIdAndLecture(entry.getId(), 2L));
        assertEquals(1, jdbc().queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE id = ?", Integer.class, entry.getId()));

        // 正确 id + lecture_id 恰好消费 1 行，再次删除为 0。
        assertEquals(1, waitlistMapper.deleteByIdAndLecture(entry.getId(), 1L));
        assertEquals(0, jdbc().queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE id = ?", Integer.class, entry.getId()));
        assertEquals(0, waitlistMapper.deleteByIdAndLecture(entry.getId(), 1L));
    }

    @Test
    void deleteByLectureAndStudentReturnsAffectedRowsAndRequiresLectureMatch() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(1L, 102L, "normal", "2026-12-01T08:01:00Z");
        insertWaitlistEntry(2L, 101L, "normal", "2026-12-01T08:02:00Z");

        // lecture_id 不匹配或 student 不匹配均不删除任何行。
        assertEquals(0, waitlistMapper.deleteByLectureAndStudent(2L, 102L));
        assertEquals(0, waitlistMapper.deleteByLectureAndStudent(3L, 101L));
        assertEquals(0, waitlistMapper.deleteByLectureAndStudent(1L, 999L));
        assertEquals(3, jdbc().queryForObject("SELECT COUNT(*) FROM waitlist_entry", Integer.class));

        // 精确 (lecture_id, student_id) 删除 1 行；其他讲座的同学生不受影响，重复删除为 0。
        assertEquals(1, waitlistMapper.deleteByLectureAndStudent(1L, 101L));
        assertEquals(0, waitlistMapper.deleteByLectureAndStudent(1L, 101L));
        assertEquals(2, jdbc().queryForObject("SELECT COUNT(*) FROM waitlist_entry", Integer.class));
        assertEquals(1, jdbc().queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = 2 AND student_id = 101", Integer.class));
        assertEquals(1, jdbc().queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = 1 AND student_id = 102", Integer.class));
    }

    @Test
    void findByLectureAndStudentReturnsExactRowOrNull() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(2L, 101L, "front", "2026-12-01T09:00:00Z");

        WaitlistEntry entry = waitlistMapper.findByLectureAndStudent(1L, 101L);

        assertNotNull(entry);
        assertEquals(1L, entry.getLectureId());
        assertEquals(101L, entry.getStudentId());
        assertEquals("normal", entry.getCohort());
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), entry.getSortTs());
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), entry.getJoinedAt());

        // 其他讲座的同学生、本讲座的其他学生均查不到。
        assertNull(waitlistMapper.findByLectureAndStudent(1L, 999L));
        assertNull(waitlistMapper.findByLectureAndStudent(3L, 101L));
    }

    @Test
    void findByLectureOrderedOrdersFrontThenNormalBySortTsThenId() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:03:00Z");
        insertWaitlistEntry(1L, 102L, "front", "2026-12-01T09:00:00Z"); // front 即使 sort_ts 最晚也排第一
        insertWaitlistEntry(1L, 103L, "normal", "2026-12-01T08:01:00Z");
        insertWaitlistEntry(2L, 201L, "normal", "2026-12-01T08:00:00Z"); // 其他讲座不参与

        List<WaitlistEntry> entries = waitlistMapper.findByLectureOrdered(1L);

        assertEquals(List.of(102L, 103L, 101L),
                entries.stream().map(WaitlistEntry::getStudentId).toList());
        assertTrue(waitlistMapper.findByLectureOrdered(999L).isEmpty());
    }

    @Test
    void deleteByLectureDeletesOnlyThatLectureAndReturnsAffectedRows() {
        insertWaitlistEntry(1L, 101L, "normal", "2026-12-01T08:00:00Z");
        insertWaitlistEntry(1L, 102L, "normal", "2026-12-01T08:01:00Z");
        insertWaitlistEntry(2L, 101L, "normal", "2026-12-01T08:02:00Z");

        // 整场删除 1 的影响行数为 2，重复删除为 0（幂等），其他讲座不受影响。
        assertEquals(2, waitlistMapper.deleteByLecture(1L));
        assertEquals(0, waitlistMapper.deleteByLecture(1L));
        assertEquals(1, jdbc().queryForObject("SELECT COUNT(*) FROM waitlist_entry", Integer.class));
        assertEquals(1, jdbc().queryForObject(
                "SELECT COUNT(*) FROM waitlist_entry WHERE lecture_id = 2", Integer.class));
    }

    private void insertWaitlistEntry(Long lectureId, Long studentId, String cohort, String sortTs) {
        waitlistMapper.insert(entry(lectureId, studentId, cohort, Instant.parse(sortTs), Instant.parse(sortTs)));
    }

    private WaitlistEntry entry(Long lectureId, Long studentId, String cohort, Instant sortTs, Instant joinedAt) {
        WaitlistEntry entry = new WaitlistEntry();
        entry.setLectureId(lectureId);
        entry.setStudentId(studentId);
        entry.setCohort(cohort);
        entry.setSortTs(sortTs);
        entry.setJoinedAt(joinedAt);
        return entry;
    }

    private Instant ts(JdbcTemplate jdbc, String column, Long id) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        return jdbc.queryForObject("SELECT " + column + " FROM waitlist_entry WHERE id = ?",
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
            dataSource.setUrl("jdbc:h2:mem:waitlistmappertest;MODE=MySQL;DB_CLOSE_DELAY=-1");
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
