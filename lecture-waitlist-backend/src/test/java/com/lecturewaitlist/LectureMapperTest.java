package com.lecturewaitlist;

import com.lecturewaitlist.domain.Lecture;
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
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
