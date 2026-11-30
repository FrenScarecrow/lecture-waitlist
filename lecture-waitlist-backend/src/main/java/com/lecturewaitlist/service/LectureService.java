package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.controller.CreateLectureRequest;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.mapper.LectureMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 发布讲座（1-1）：校验业务规则，派生 {@code reg_deadline = start_at − 30min}，
 * 以注入的 {@link Clock}（UTC）写 {@code created_at}，insert 并返回。
 * 列表（1-2）：只读查未结束讲座，余量由 SQL 派生，状态读时按 {@code start_at}/{@code end_at} 派生（ADR-011）。
 * 规则 2：写操作在 {@code @Transactional} 内完成；规则 19：时间经 {@link Clock}，禁止直接 now()。
 */
@Service
public class LectureService {

    private static final Duration REG_DEADLINE_BEFORE_START = Duration.ofMinutes(30);
    private static final Duration MIN_REG_WINDOW = Duration.ofMinutes(30);
    private static final String STATUS_PUBLISHED = "已发布";
    private static final String STATUS_STARTED = "已开始";

    private final LectureMapper lectureMapper;
    private final Clock clock;

    public LectureService(LectureMapper lectureMapper, Clock clock) {
        this.lectureMapper = lectureMapper;
        this.clock = clock;
    }

    @Transactional
    public Lecture create(CreateLectureRequest request) {
        Instant now = clock.instant();
        Instant startAt = request.startAt();
        Instant endAt = request.endAt();
        Instant regDeadline = startAt.minus(REG_DEADLINE_BEFORE_START);

        if (!endAt.isAfter(startAt)) {
            throw new BizException("VALIDATION_ERROR", "结束时间必须晚于开始时间", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        Instant regOpenAt = request.regOpenAt();
        if (regOpenAt != null) {
            if (regOpenAt.isBefore(now)) {
                throw new BizException("VALIDATION_ERROR", "报名开始时间不能早于当前时间", HttpStatus.UNPROCESSABLE_ENTITY);
            }
            if (regOpenAt.isAfter(regDeadline.minus(MIN_REG_WINDOW))) {
                throw new BizException("VALIDATION_ERROR", "报名开始时间太晚，报名窗口不足 30 分钟", HttpStatus.UNPROCESSABLE_ENTITY);
            }
        } else {
            // 留空默认当前时间（= 发布时间），发布即开放报名
            regOpenAt = now;
        }

        Lecture lecture = new Lecture();
        lecture.setTitle(request.title());
        lecture.setStartAt(startAt);
        lecture.setEndAt(endAt);
        lecture.setCapacity(request.capacity());
        lecture.setRegOpenAt(regOpenAt);
        lecture.setRegDeadline(regDeadline);
        lecture.setLocation(normalizeOptional(request.location()));
        lecture.setSpeaker(normalizeOptional(request.speaker()));
        lecture.setType(normalizeOptional(request.type()));
        lecture.setCreatedAt(now);

        lectureMapper.insert(lecture);
        return lecture;
    }

    /**
     * 只读列表（规则 2：只读请求不加事务）。
     * 列表 SQL 已过滤 {@code end_at > now}，故 status 只可能是「已发布」或「已开始」。
     */
    public List<LectureListItem> list() {
        Instant now = clock.instant();
        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(now);
        for (LectureListItem item : items) {
            item.setStatus(deriveStatus(item, now));
        }
        return items;
    }

    private static String deriveStatus(LectureListItem item, Instant now) {
        // ADR-011：已发布 = now < start_at；已开始 = start_at ≤ now < end_at（end_at > now 已由 SQL 保证）
        return now.isBefore(item.getStartAt()) ? STATUS_PUBLISHED : STATUS_STARTED;
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
