package com.lecturewaitlist;

import com.lecturewaitlist.config.SchedulingConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2-4 生产调度接线测试：验证 {@link SchedulingConfig} 的属性开关与真实上下文中的 @Scheduled 注册，
 * 防止“测试关调度、调度测试直接调方法”掩盖属性前缀写错或 {@code @EnableScheduling} 丢失。
 */
@SpringBootTest(properties = {
        "app.waitlist-clear.scheduler.enabled=true",
        "spring.datasource.url=jdbc:h2:mem:schedulingwiring;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:cancelpromotion-schema.sql"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class SchedulingWiringTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(SchedulingConfig.class);

    @Autowired
    private ScheduledTaskHolder scheduledTaskHolder;

    @Test
    void schedulingConfigIsRegisteredWhenPropertyIsMissing() {
        contextRunner.run(context -> assertTrue(context.containsBean("schedulingConfig"),
                "无 app.waitlist-clear.scheduler.enabled 属性时应默认装配 @EnableScheduling"));
    }

    @Test
    void schedulingConfigIsAbsentWhenExplicitlyDisabled() {
        contextRunner.withPropertyValues("app.waitlist-clear.scheduler.enabled=false")
                .run(context -> assertFalse(context.containsBean("schedulingConfig"),
                        "显式关闭时不应装配 SchedulingConfig"));
    }

    @Test
    void productionContextRegistersWaitlistClearTask() {
        assertTrue(scheduledTaskHolder.getScheduledTasks().stream()
                        .anyMatch(task -> task.getTask().getRunnable().toString()
                                .contains("WaitlistClearScheduler.clearExpiredWaitlists")),
                "启用调度时上下文应注册 WaitlistClearScheduler.clearExpiredWaitlists 任务");
    }
}
