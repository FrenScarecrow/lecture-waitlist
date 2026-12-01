package com.lecturewaitlist.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 规则 16/ADR-011：启用进程内定时任务（候补截止清空）。
 * <p>{@code app.waitlist-clear.scheduler.enabled} 默认开（生产随应用启动）；测试默认关，
 * 避免真实 60s 墙钟后台任务干扰既有 {@code @SpringBootTest}。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "app.waitlist-clear.scheduler", name = "enabled", matchIfMissing = true)
public class SchedulingConfig {
}
