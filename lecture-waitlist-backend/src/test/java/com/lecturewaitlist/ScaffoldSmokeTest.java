package com.lecturewaitlist;

import com.lecturewaitlist.common.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚手架冒烟测试（纯单元测试，不加载 Spring 上下文、不依赖 DB）。
 * 验证：统一 envelope 结构 + seed 账号的 BCrypt 哈希可匹配（账号可登录）。
 */
class ScaffoldSmokeTest {

    @Test
    void envelopeCarriesCodeMessageData() {
        ApiResponse<String> resp = ApiResponse.ok("hello");
        assertEquals("OK", resp.code());
        assertEquals("success", resp.message());
        assertEquals("hello", resp.data());
    }

    @Test
    void seededAdminPasswordMatches() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String hash = "$2a$10$CxfUV/pvlnpL77iZuNjlruAQr0Ap4IKVySGqHvmBYsvDp7YPmdIg.";
        assertTrue(encoder.matches("admin123", hash), "管理员账号应可登录");
    }

    @Test
    void seededStudentPasswordMatches() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String hash = "$2a$10$/trbU5Fz1eRE5aq6pMmj7OOF3DCVXkfMsp3YN2OojxRZ2Bns2OQ0e";
        assertTrue(encoder.matches("student123", hash), "学生账号应可登录");
    }
}
