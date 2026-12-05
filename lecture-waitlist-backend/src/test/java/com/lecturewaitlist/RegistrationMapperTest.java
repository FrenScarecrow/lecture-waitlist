package com.lecturewaitlist;

import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.mapper.RegistrationMapper;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RegistrationMapper SQL/列映射切片测试（H2 MySQL 兼容模式，不连真实 MySQL）。
 * 验证 insert 写对各列（含 DATETIME→UTC Instant 回读）、countByLecture、countByLectureAndStudent 计数。
 */
@MybatisTest(properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(RegistrationMapperTest.DataSourceConfig.class)
@Sql(scripts = "/registrationmapper-schema.sql")
class RegistrationMapperTest {

    @Autowired
    private RegistrationMapper registrationMapper;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @Test
    void insertMapsAllColumnsAndBackfillsId() {
        Registration registration = registration(7L, 2L, "direct",
                Instant.parse("2026-12-01T08:00:00Z"), Instant.parse("2026-12-01T08:00:00Z"));

        int rows = registrationMapper.insert(registration);

        assertEquals(1, rows);
        assertNotNull(registration.getId());
        assertTrue(registration.getId() > 0);

        JdbcTemplate jdbc = jdbc();
        assertEquals(7L, jdbc.queryForObject("SELECT lecture_id FROM registration WHERE id = ?", Long.class, registration.getId()));
        assertEquals(2L, jdbc.queryForObject("SELECT student_id FROM registration WHERE id = ?", Long.class, registration.getId()));
        assertEquals("direct", jdbc.queryForObject("SELECT source FROM registration WHERE id = ?", String.class, registration.getId()));
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), ts(jdbc, "registered_at", registration.getId()));
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), ts(jdbc, "first_entered_at", registration.getId()));
    }

    @Test
    void countByLectureCountsOnlyThatLecture() {
        insertRegistration(1L, 101L);
        insertRegistration(1L, 102L);
        insertRegistration(1L, 103L);
        insertRegistration(2L, 201L);
        insertRegistration(2L, 202L);

        assertEquals(3, registrationMapper.countByLecture(1L));
        assertEquals(2, registrationMapper.countByLecture(2L));
        assertEquals(0, registrationMapper.countByLecture(3L));
    }

    @Test
    void countByLectureAndStudentCountsExactMatch() {
        insertRegistration(1L, 101L);
        insertRegistration(1L, 102L);
        insertRegistration(2L, 101L);

        assertEquals(1, registrationMapper.countByLectureAndStudent(1L, 101L));
        assertEquals(1, registrationMapper.countByLectureAndStudent(2L, 101L));
        assertEquals(0, registrationMapper.countByLectureAndStudent(1L, 999L));
        assertEquals(0, registrationMapper.countByLectureAndStudent(3L, 101L));
    }

    @Test
    void deleteByLectureAndStudentDeletesExactRowAndReturnsAffectedCount() {
        insertRegistration(1L, 101L);
        insertRegistration(1L, 102L);
        insertRegistration(2L, 101L);

        assertEquals(1, registrationMapper.deleteByLectureAndStudent(1L, 101L));
        // 已删除，再次删除影响 0 行
        assertEquals(0, registrationMapper.deleteByLectureAndStudent(1L, 101L));
        // 讲座/学生不匹配影响 0 行
        assertEquals(0, registrationMapper.deleteByLectureAndStudent(1L, 999L));
        assertEquals(0, registrationMapper.deleteByLectureAndStudent(3L, 101L));

        // 其余行不受影响
        assertEquals(1, registrationMapper.countByLecture(1L));
        assertEquals(1, registrationMapper.countByLecture(2L));
    }

    @Test
    void findByLectureOrderedSortsByRegisteredAtThenId() {
        insertRegistrationAt(1L, 101L, Instant.parse("2026-12-01T09:00:00Z"));
        insertRegistrationAt(1L, 102L, Instant.parse("2026-12-01T08:00:00Z"));
        insertRegistrationAt(1L, 103L, Instant.parse("2026-12-01T07:00:00Z"));
        insertRegistrationAt(2L, 201L, Instant.parse("2026-12-01T06:00:00Z"));
        // 同一报名时间：id 升序兜底（插入顺序即 id 顺序）。
        insertRegistrationAt(1L, 104L, Instant.parse("2026-12-01T08:00:00Z"));

        List<Registration> rows = registrationMapper.findByLectureOrdered(1L);

        assertEquals(List.of(103L, 102L, 104L, 101L),
                rows.stream().map(Registration::getStudentId).toList());
    }

    @Test
    void findLatestByLectureBreaksRegisteredAtTiesByIdDesc() {
        Instant same = Instant.parse("2026-12-01T08:00:00Z");
        insertRegistrationAt(1L, 101L, same);
        insertRegistrationAt(1L, 102L, same);

        // registered_at 相同：后插入（id 更大）者先返回。
        List<Registration> latestOne = registrationMapper.findLatestByLecture(1L, 1);
        assertEquals(List.of(102L), latestOne.stream().map(Registration::getStudentId).toList());

        List<Registration> latestBoth = registrationMapper.findLatestByLecture(1L, 2);
        assertEquals(List.of(102L, 101L), latestBoth.stream().map(Registration::getStudentId).toList());
    }

    private void insertRegistration(Long lectureId, Long studentId) {
        Registration registration = registration(lectureId, studentId, "direct",
                Instant.parse("2026-12-01T08:00:00Z"), Instant.parse("2026-12-01T08:00:00Z"));
        registrationMapper.insert(registration);
    }

    private void insertRegistrationAt(Long lectureId, Long studentId, Instant registeredAt) {
        Registration registration = registration(lectureId, studentId, "direct", registeredAt, registeredAt);
        registrationMapper.insert(registration);
    }

    private Registration registration(Long lectureId, Long studentId, String source,
                                      Instant registeredAt, Instant firstEnteredAt) {
        Registration registration = new Registration();
        registration.setLectureId(lectureId);
        registration.setStudentId(studentId);
        registration.setSource(source);
        registration.setRegisteredAt(registeredAt);
        registration.setFirstEnteredAt(firstEnteredAt);
        return registration;
    }

    private Instant ts(JdbcTemplate jdbc, String column, Long id) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        return jdbc.queryForObject("SELECT " + column + " FROM registration WHERE id = ?",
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
            dataSource.setUrl("jdbc:h2:mem:registrationmappertest;MODE=MySQL;DB_CLOSE_DELAY=-1");
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
