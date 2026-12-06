package com.lecturewaitlist;

import com.lecturewaitlist.common.ApiResponse;
import com.lecturewaitlist.controller.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * NFR-4 启动可用性测试：以完整生产上下文启动（不含任何外部服务），断言健康检查可用。
 * <p>与 {@link SchedulingWiringTest} 共用同一套零外部依赖的上下文配置（H2 内存库替代 MySQL、
 * 关闭 Flyway），验证的不只是「某个 Mapper 能注入」，而是「整个应用能起来并对外报告 UP」。
 * 真实部署路径（MySQL + 一条命令构建启动）由 README 的「构建」「启动」「验收路径」三节覆盖。
 */
@SpringBootTest(properties = {
        "app.waitlist-clear.scheduler.enabled=true",
        "spring.datasource.url=jdbc:h2:mem:startuphealth;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:cancelpromotion-schema.sql"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class StartupHealthTest {

    @Autowired
    private HealthController healthController;

    @Test
    void productionContextStartsAndReportsUp() {
        ApiResponse<Map<String, Object>> body = healthController.health();

        assertEquals("OK", body.code());
        assertEquals("success", body.message());
        assertEquals("UP", body.data().get("status"));
        assertEquals("lecture-waitlist-backend", body.data().get("service"));
    }
}
