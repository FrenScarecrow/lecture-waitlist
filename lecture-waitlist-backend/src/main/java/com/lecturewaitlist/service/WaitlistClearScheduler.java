package com.lecturewaitlist.service;

import com.lecturewaitlist.mapper.LectureMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 2-4 截止清空候补的进程内定时任务（规则 16/ADR-011）。
 * <p>Spring {@link Scheduled} {@code fixedDelay = 60s}：随应用启动、跑在同一 JVM 内，不是独立进程；
 * 每轮扫描 {@code reg_deadline < now} 且仍有候补行的讲座（最多 20 场，{@code ORDER BY reg_deadline, id}），
 * 逐场调用不同 bean 的 {@link LectureService#clearExpiredWaitlist(Long)}，使每场各自拥有独立事务。
 * <p>扫描本身不加锁；单场失败只记录 error（含 lectureId）并继续下一场，避免一场故障中止整轮、
 * 让按 {@code reg_deadline, id} 排在后面的到期讲座长期得不到处理。每场事务独立，失败场下一轮重试。
 */
@Component
public class WaitlistClearScheduler {

    private static final Logger log = LoggerFactory.getLogger(WaitlistClearScheduler.class);

    /** 规则 16：每轮最多处理 20 场，超出留待下一轮，避免单轮长事务。 */
    static final int MAX_LECTURES_PER_RUN = 20;

    private final LectureMapper lectureMapper;
    private final LectureService lectureService;
    private final Clock clock;

    public WaitlistClearScheduler(LectureMapper lectureMapper, LectureService lectureService, Clock clock) {
        this.lectureMapper = lectureMapper;
        this.lectureService = lectureService;
        this.clock = clock;
    }

    /** 跑一轮清空（规则 19：{@code now} 经注入 {@link Clock}，测试可固定时钟直接调用本方法）。 */
    @Scheduled(fixedDelay = 60_000)
    public void clearExpiredWaitlists() {
        Instant now = clock.instant();
        List<Long> lectureIds = lectureMapper.findExpiredWaitlistIds(now, MAX_LECTURES_PER_RUN);
        for (Long lectureId : lectureIds) {
            try {
                lectureService.clearExpiredWaitlist(lectureId);
            } catch (Exception e) {
                // 每场已是独立事务：失败场整体回滚，记录后继续本轮其余讲座，失败场下一轮重试。
                log.error("候补清空失败，跳过该场并继续本轮：lectureId={}", lectureId, e);
            }
        }
    }
}
