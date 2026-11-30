package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.controller.CreateLectureRequest;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.mapper.LectureMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * 发布讲座（1-1）：校验业务规则，派生 {@code reg_deadline = start_at − 30min}，
 * 以注入的 {@link Clock}（UTC）写 {@code created_at}，insert 并返回。
 * 规则 2：写操作在 {@code @Transactional} 内完成；规则 19：时间经 {@link Clock}，禁止直接 now()。
 */
@Service
public class LectureService {

    private static final Duration REG_DEADLINE_BEFORE_START = Duration.ofMinutes(30);
    private static final Duration MIN_REG_WINDOW = Duration.ofMinutes(30);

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
            if (!regOpenAt.isAfter(now)) {
                throw new BizException("VALIDATION_ERROR", "报名开始时间必须晚于当前时间", HttpStatus.UNPROCESSABLE_ENTITY);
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

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
