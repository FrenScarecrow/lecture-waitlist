package com.lecturewaitlist.service;

import com.lecturewaitlist.domain.AdminLectureOverviewItem;
import com.lecturewaitlist.domain.AdminLectureOverviewRow;
import com.lecturewaitlist.mapper.LectureMapper;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 4-1 管理端讲座总览：只读返回全部讲座（含已结束）及报名/候补读时计数。
 * <p>规则 1：Controller 只调本方法，SQL 只在 {@link LectureMapper}；规则 2：单次查询的只读接口不加事务；
 * 规则 7：时间一律 UTC，{@code status} 用注入 {@link Clock} 派生（ADR-011），不落库、不由前端计算。
 * <p>三态口径与 {@code LectureService.deriveStatus} 一致（已发布 = {@code now < start_at}；
 * 已开始 = {@code start_at ≤ now < end_at}；已结束 = {@code now ≥ end_at}），但因列表含已结束讲座而扩出第三种状态，
 * 故在本服务内独立实现，不动既有服务。
 */
@Service
public class AdminLectureOverviewService {

    private static final String STATUS_PUBLISHED = "已发布";
    private static final String STATUS_STARTED = "已开始";
    private static final String STATUS_ENDED = "已结束";

    private final LectureMapper lectureMapper;
    private final Clock clock;

    public AdminLectureOverviewService(LectureMapper lectureMapper, Clock clock) {
        this.lectureMapper = lectureMapper;
        this.clock = clock;
    }

    /**
     * 全部讲座总览，按 {@code start_at DESC, id DESC}（排序由 SQL 保证）；无讲座返回空列表。
     */
    public List<AdminLectureOverviewItem> list() {
        Instant now = clock.instant();
        return lectureMapper.findAllWithCounts().stream()
                .map(row -> toItem(row, now))
                .toList();
    }

    private static AdminLectureOverviewItem toItem(AdminLectureOverviewRow row, Instant now) {
        return new AdminLectureOverviewItem(
                row.getId(),
                row.getTitle(),
                row.getStartAt(),
                row.getEndAt(),
                row.getCapacity(),
                deriveStatus(row, now),
                row.getRegisteredCount(),
                row.getWaitlistedCount());
    }

    private static String deriveStatus(AdminLectureOverviewRow row, Instant now) {
        if (now.isBefore(row.getStartAt())) {
            return STATUS_PUBLISHED;
        }
        return now.isBefore(row.getEndAt()) ? STATUS_STARTED : STATUS_ENDED;
    }
}
