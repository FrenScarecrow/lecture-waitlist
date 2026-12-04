package com.lecturewaitlist;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import com.lecturewaitlist.service.RegistrationExportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 3-2 报名名单导出集成测试（真实 mappers + H2 MODE=MySQL）。
 * 覆盖 I/O 矩阵：报名时间升序、报名者在前/候补者按顺序号在后、空名单、特殊字符转义、
 * 公式注入前缀、UTC→Asia/Shanghai 时间格式、用户缺失、已结束讲座仍可导出、讲座不存在 404。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:registrationexportservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Sql(scripts = {"/cancelpromotion-schema.sql", "/usermapper-schema.sql"})
class RegistrationExportServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final Instant T3 = Instant.parse("2026-12-01T07:20:00Z");
    private static final String HEADER = "\uFEFF学号,姓名,状态,报名时间,候补顺序\r\n";

    @Autowired
    private RegistrationExportService registrationExportService;

    @Autowired
    private LectureMapper lectureMapper;

    @Autowired
    private RegistrationMapper registrationMapper;

    @Autowired
    private WaitlistMapper waitlistMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void exportsRegistrationsOrderedByRegisteredAtInShanghaiTime() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "学生一");
        insertUser(102L, "20260102", "学生二");
        insertUser(103L, "20260103", "学生三");
        // 故意乱序写入：导出须按报名时间升序。
        insertRegistration(lectureId, 101L, T3);
        insertRegistration(lectureId, 103L, T1);
        insertRegistration(lectureId, 102L, T2);

        byte[] bytes = export(lectureId);

        assertEquals(0xEF, bytes[0] & 0xFF);
        assertEquals(0xBB, bytes[1] & 0xFF);
        assertEquals(0xBF, bytes[2] & 0xFF);
        assertEquals(HEADER
                + "20260103,学生三,报名,2026-12-01 15:00:00,\r\n"
                + "20260102,学生二,报名,2026-12-01 15:10:00,\r\n"
                + "20260101,学生一,报名,2026-12-01 15:20:00,\r\n",
                new String(bytes, StandardCharsets.UTF_8));
    }

    @Test
    void exportsRegistrationsBeforeWaitlistWithSequentialQueuePosition() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "报名一");
        insertUser(102L, "20260102", "报名二");
        insertUser(103L, "20260103", "候补一");
        insertUser(104L, "20260104", "候补二");
        insertUser(105L, "20260105", "候补三");

        insertRegistration(lectureId, 102L, T2);
        insertRegistration(lectureId, 101L, T1);
        // 候补顺序与读时队列位置同口径：front 优先，其次 sort_ts。
        insertWaitlist(lectureId, 103L, "normal", T1);
        insertWaitlist(lectureId, 105L, "normal", T2);
        insertWaitlist(lectureId, 104L, "front", T3);

        assertEquals(HEADER
                + "20260101,报名一,报名,2026-12-01 15:00:00,\r\n"
                + "20260102,报名二,报名,2026-12-01 15:10:00,\r\n"
                + "20260104,候补二,候补,,1\r\n"
                + "20260103,候补一,候补,,2\r\n"
                + "20260105,候补三,候补,,3\r\n",
                exportText(lectureId));
    }

    @Test
    void emptyListExportsBomAndHeaderOnly() {
        Long lectureId = createLecture();

        assertEquals(HEADER, exportText(lectureId));
    }

    @Test
    void escapesCommaQuoteAndNewline() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "张,三");
        insertUser(102L, "20260102", "李\"四");
        insertUser(103L, "20260103", "王\n五");
        insertRegistration(lectureId, 101L, T1);
        insertRegistration(lectureId, 102L, T2);
        insertRegistration(lectureId, 103L, T3);

        assertEquals(HEADER
                + "20260101,\"张,三\",报名,2026-12-01 15:00:00,\r\n"
                + "20260102,\"李\"\"四\",报名,2026-12-01 15:10:00,\r\n"
                + "20260103,\"王\n五\",报名,2026-12-01 15:20:00,\r\n",
                exportText(lectureId));
    }

    @Test
    void prefixesFormulaInjectionCharactersWithSingleQuote() {
        Long lectureId = createLecture();
        insertUser(101L, "20260101", "=SUM(A1)");
        insertUser(102L, "20260102", "+86");
        insertUser(103L, "20260103", "-test");
        insertUser(104L, "20260104", "@cmd");
        insertRegistration(lectureId, 101L, T1);
        insertRegistration(lectureId, 102L, T1);
        insertRegistration(lectureId, 103L, T1);
        insertRegistration(lectureId, 104L, T1);

        assertEquals(HEADER
                + "20260101,'=SUM(A1),报名,2026-12-01 15:00:00,\r\n"
                + "20260102,'+86,报名,2026-12-01 15:00:00,\r\n"
                + "20260103,'-test,报名,2026-12-01 15:00:00,\r\n"
                + "20260104,'@cmd,报名,2026-12-01 15:00:00,\r\n",
                exportText(lectureId));
    }

    @Test
    void missingUserYieldsEmptyUsernameAndName() {
        Long lectureId = createLecture();
        insertRegistration(lectureId, 999L, T1);

        assertEquals(HEADER + ",,报名,2026-12-01 15:00:00,\r\n", exportText(lectureId));
    }

    @Test
    void endedLectureStillExportsWithoutWindowRestriction() {
        Long lectureId = createEndedLecture();
        insertUser(101L, "20260101", "学生一");
        insertRegistration(lectureId, 101L, T1);

        assertEquals(HEADER + "20260101,学生一,报名,2026-12-01 15:00:00,\r\n", exportText(lectureId));
    }

    @Test
    void nonexistentLectureThrows404NotFound() {
        BizException ex = assertThrows(BizException.class,
                () -> registrationExportService.assertLectureExists(999L));

        assertEquals("NOT_FOUND", ex.getCode());
        assertEquals(404, ex.getStatus().value());
    }

    private byte[] export(Long lectureId) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            registrationExportService.writeCsv(lectureId, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private String exportText(Long lectureId) {
        return new String(export(lectureId), StandardCharsets.UTF_8);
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

    private Long createEndedLecture() {
        Lecture lecture = new Lecture();
        lecture.setTitle("已结束讲座");
        lecture.setStartAt(NOW.minus(Duration.ofHours(6)));
        lecture.setEndAt(NOW.minus(Duration.ofHours(4)));
        lecture.setCapacity(1);
        lecture.setRegOpenAt(NOW.minus(Duration.ofHours(9)));
        lecture.setRegDeadline(NOW.minus(Duration.ofHours(7)));
        lecture.setCreatedAt(NOW.minus(Duration.ofHours(10)));
        lectureMapper.insert(lecture);
        return lecture.getId();
    }

    private void insertUser(Long id, String username, String name) {
        jdbcTemplate.update("INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) " +
                        "VALUES (?, ?, 'hash', ?, 'student')",
                id, username, name);
    }

    private void insertRegistration(Long lectureId, Long studentId, Instant registeredAt) {
        Registration registration = new Registration();
        registration.setLectureId(lectureId);
        registration.setStudentId(studentId);
        registration.setSource("direct");
        registration.setRegisteredAt(registeredAt);
        registration.setFirstEnteredAt(registeredAt);
        registrationMapper.insert(registration);
    }

    private void insertWaitlist(Long lectureId, Long studentId, String cohort, Instant sortTs) {
        WaitlistEntry entry = new WaitlistEntry();
        entry.setLectureId(lectureId);
        entry.setStudentId(studentId);
        entry.setCohort(cohort);
        entry.setSortTs(sortTs);
        entry.setJoinedAt(sortTs);
        waitlistMapper.insert(entry);
    }
}
