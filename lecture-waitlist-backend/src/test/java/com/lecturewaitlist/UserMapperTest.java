package com.lecturewaitlist;

import com.lecturewaitlist.domain.User;
import com.lecturewaitlist.mapper.UserMapper;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UserMapper SQL/列映射切片测试（H2 MySQL 兼容模式，不连真实 MySQL）。
 */
@MybatisTest(properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(UserMapperTest.DataSourceConfig.class)
@Sql(scripts = "/usermapper-schema.sql")
class UserMapperTest {

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private DataSource dataSource;

    @Test
    void findByUsernameMapsColumns() {
        User user = userMapper.findByUsername("20260001");
        assertNotNull(user);
        assertEquals("20260001", user.getUsername());
        assertEquals("hash", user.getPasswordHash());
        assertEquals("学生一", user.getName());
        assertEquals("student", user.getRole());
    }

    @Test
    void findByUsernameReturnsNullForUnknownUser() {
        assertNull(userMapper.findByUsername("nobody"));
    }

    @Test
    void findByIdsReturnsMatchingUsersInBatch() {
        new JdbcTemplate(dataSource).update(
                "INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) " +
                        "VALUES (3, '20260003', 'hash3', '学生三', 'student')");

        List<User> users = userMapper.findByIds(List.of(2L, 3L, 99L));

        assertEquals(2, users.size());
        User second = users.stream().filter(u -> u.getId() == 2L).findFirst().orElseThrow();
        assertEquals("20260001", second.getUsername());
        assertEquals("学生一", second.getName());
        User third = users.stream().filter(u -> u.getId() == 3L).findFirst().orElseThrow();
        assertEquals("20260003", third.getUsername());
        assertEquals("学生三", third.getName());
    }

    @Test
    void findByIdsReturnsEmptyForUnknownAndEmptyInput() {
        assertTrue(userMapper.findByIds(List.of(99L)).isEmpty());
        assertTrue(userMapper.findByIds(List.of()).isEmpty(), "空集合不得拼出非法 IN ()");
    }

    @TestConfiguration
    static class DataSourceConfig {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName("org.h2.Driver");
            dataSource.setUrl("jdbc:h2:mem:usermappertest;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1");
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
