package com.lecturewaitlist.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 规则 19：时间相关逻辑注入 {@link Clock}，测试传固定时钟；禁止直接调 now()。
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
