package com.lecturewaitlist;

import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.mapper.AuditLogMapper;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AuditLogMapper SQL/列映射切片测试（H2 MySQL 兼容模式，不连真实 MySQL）。
 * 验证 insert 回填 id 与各列映射，以及 2-5 {@code findByLectureUpTo} 的 lecture/created_at 过滤与 id 升序。
 */
@MybatisTest(properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(AuditLogMapperTest.DataSourceConfig.class)
@Sql(scripts = "/cancelpromotion-schema.sql")
class AuditLogMapperTest {

    private static final Instant T1 = Instant.parse("2026-12-01T07:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T07:10:00Z");
    private static final Instant T3 = Instant.parse("2026-12-01T07:20:00Z");

    @Autowired
    private AuditLogMapper auditLogMapper;

    @Test
    void insertMapsAllColumnsAndBackfillsId() {
        AuditLog audit = new AuditLog();
        audit.setActorId(101L);
        audit.setActorType("user");
        audit.setLectureId(7L);
        audit.setAction("join");
        audit.setSeq(2);
        audit.setCohort("normal");
        audit.setSortTs(T1);
        audit.setAfter("{\"id\":11,\"studentId\":101}");
        audit.setCreatedAt(T2);

        assertEquals(1, auditLogMapper.insert(audit));
        assertNotNull(audit.getId());
        assertTrue(audit.getId() > 0);

        List<AuditLog> rows = auditLogMapper.findByLectureUpTo(7L, T2);
        assertEquals(1, rows.size());
        AuditLog saved = rows.get(0);
        assertEquals(audit.getId(), saved.getId());
        assertEquals(101L, saved.getActorId());
        assertEquals("user", saved.getActorType());
        assertEquals(7L, saved.getLectureId());
        assertEquals("join", saved.getAction());
        assertEquals(2, saved.getSeq());
        assertEquals("normal", saved.getCohort());
        assertEquals(T1, saved.getSortTs());
        assertEquals("{\"id\":11,\"studentId\":101}", saved.getAfter());
        assertEquals(T2, saved.getCreatedAt());
    }

    @Test
    void findByLectureUpToFiltersLectureAndCreatedAtThenOrdersById() {
        insertAudit(1L, "join", T1);
        insertAudit(1L, "leave", T2);
        insertAudit(1L, "clear", T3);
        insertAudit(2L, "join", T2);

        // at 包含边界：created_at <= at。
        List<AuditLog> upToT2 = auditLogMapper.findByLectureUpTo(1L, T2);
        assertEquals(List.of("join", "leave"), upToT2.stream().map(AuditLog::getAction).toList());

        // 只返回该讲座的事件。
        assertEquals(List.of("join"), auditLogMapper.findByLectureUpTo(2L, T3)
                .stream().map(AuditLog::getAction).toList());

        // 早于全部事件：空。
        assertTrue(auditLogMapper.findByLectureUpTo(1L, T1.minusSeconds(1)).isEmpty());

        // 同一 created_at 的两行按自增 id 升序（同一秒内仍保序）。
        AuditLog sameSecondFirst = insertAudit(3L, "join", T2);
        AuditLog sameSecondSecond = insertAudit(3L, "join", T2);
        List<AuditLog> sameSecond = auditLogMapper.findByLectureUpTo(3L, T2);
        assertEquals(List.of(sameSecondFirst.getId(), sameSecondSecond.getId()),
                sameSecond.stream().map(AuditLog::getId).toList());
    }

    private AuditLog insertAudit(Long lectureId, String action, Instant createdAt) {
        AuditLog audit = new AuditLog();
        audit.setActorType("system");
        audit.setLectureId(lectureId);
        audit.setAction(action);
        audit.setCreatedAt(createdAt);
        auditLogMapper.insert(audit);
        return audit;
    }

    @TestConfiguration
    static class DataSourceConfig {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName("org.h2.Driver");
            dataSource.setUrl("jdbc:h2:mem:auditlogmappertest;MODE=MySQL;DB_CLOSE_DELAY=-1");
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
