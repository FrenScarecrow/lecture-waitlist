package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.controller.CreateLectureRequest;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import org.springframework.dao.DuplicateKeyException;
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
 * 报名（1-3）：写事务第一步锁 {@code lecture} 行后校验窗口/查重/容量，再写 {@code registration}。
 * 取消报名（1-4）：写事务第一步锁 {@code lecture} 行后校验窗口，硬删除该学生的 {@code registration} 行释放名额。
 * 加入候补（2-1）：写事务第一步锁 {@code lecture} 行后校验窗口/满员/查重，再写 {@code waitlist_entry} 并返回读时顺序号。
 * 规则 2：写操作在 {@code @Transactional} 内完成；规则 19：时间经 {@link Clock}，禁止直接 now()。
 */
@Service
public class LectureService {

    private static final Duration REG_DEADLINE_BEFORE_START = Duration.ofMinutes(30);
    private static final Duration MIN_REG_WINDOW = Duration.ofMinutes(30);
    private static final String STATUS_PUBLISHED = "已发布";
    private static final String STATUS_STARTED = "已开始";

    private final LectureMapper lectureMapper;
    private final RegistrationMapper registrationMapper;
    private final WaitlistMapper waitlistMapper;
    private final Clock clock;

    public LectureService(LectureMapper lectureMapper, RegistrationMapper registrationMapper,
                          WaitlistMapper waitlistMapper, Clock clock) {
        this.lectureMapper = lectureMapper;
        this.registrationMapper = registrationMapper;
        this.waitlistMapper = waitlistMapper;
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
     * 列表 SQL 已过滤 {@code end_at > now}，故 status 只可能是「已发布」或「已开始」；
     * {@code registered} 由 SQL 按当前学生 id 派生（1-4）。
     */
    public List<LectureListItem> list(Long studentId) {
        Instant now = clock.instant();
        List<LectureListItem> items = lectureMapper.findNotEndedWithRemaining(now, studentId);
        for (LectureListItem item : items) {
            item.setStatus(deriveStatus(item, now));
        }
        return items;
    }

    /**
     * 报名讲座（1-3）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才校验窗口、查重、计数容量、写行。
     * 时间一律 UTC（规则 7）；{@code source='direct'}、{@code first_entered_at = registered_at = now}（ADR-004）。
     * {@code DuplicateKeyException} 兜底映射为 {@code ALREADY_REGISTERED}（规则 8），唯一约束是并发最后防线（规则 9）。
     */
    @Transactional
    public void register(Long lectureId, Long studentId) {
        Instant now = clock.instant();

        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行，之后才允许 COUNT / 查重 / 写报名。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        // 报名窗口：reg_open_at ≤ now < reg_deadline；reg_open_at 为空表示发布即开放（无下限）。
        if (lecture.getRegOpenAt() != null && now.isBefore(lecture.getRegOpenAt())) {
            throw new BizException("REG_WINDOW_CLOSED", "报名尚未开始", HttpStatus.CONFLICT);
        }
        if (!now.isBefore(lecture.getRegDeadline())) {
            throw new BizException("REG_WINDOW_CLOSED", "报名已截止", HttpStatus.CONFLICT);
        }

        // 查重优先于满员（避免「已报名但满员」误报满员）；唯一约束仍兜底。
        if (registrationMapper.countByLectureAndStudent(lectureId, studentId) > 0) {
            throw new BizException("ALREADY_REGISTERED", "已报名该讲座", HttpStatus.CONFLICT);
        }

        if (registrationMapper.countByLecture(lectureId) >= lecture.getCapacity()) {
            throw new BizException("LECTURE_FULL", "讲座已满", HttpStatus.CONFLICT);
        }

        Registration registration = new Registration();
        registration.setLectureId(lectureId);
        registration.setStudentId(studentId);
        registration.setSource("direct");
        registration.setRegisteredAt(now);
        registration.setFirstEnteredAt(now);

        try {
            registrationMapper.insert(registration);
        } catch (DuplicateKeyException e) {
            throw new BizException("ALREADY_REGISTERED", "已报名该讲座", HttpStatus.CONFLICT);
        }
    }

    /**
     * 取消报名（1-4）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才校验窗口、硬删除该学生的报名行（ADR-004）。
     * 删 0 行 = 未报名 → 404；讲座不存在（锁行返回空）→ 404；窗口外 → 409 {@code REG_WINDOW_CLOSED}。
     * 本故事只释放名额，不调用 {@code promoteOne()}（补位属 2-2，届时在同一事务内接入）。
     */
    @Transactional
    public void cancelRegistration(Long lectureId, Long studentId) {
        Instant now = clock.instant();

        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        // 取消窗口与报名一致：reg_open_at ≤ now < reg_deadline；reg_open_at 为空表示发布即开放（无下限）。
        if (lecture.getRegOpenAt() != null && now.isBefore(lecture.getRegOpenAt())) {
            throw new BizException("REG_WINDOW_CLOSED", "取消报名尚未开始", HttpStatus.CONFLICT);
        }
        if (!now.isBefore(lecture.getRegDeadline())) {
            throw new BizException("REG_WINDOW_CLOSED", "取消报名已截止", HttpStatus.CONFLICT);
        }

        int deleted = registrationMapper.deleteByLectureAndStudent(lectureId, studentId);
        if (deleted == 0) {
            throw new BizException("NOT_FOUND", "未报名该讲座", HttpStatus.NOT_FOUND);
        }
    }

    /**
     * 加入候补（2-1）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才校验窗口、已报名、满员、查重、写行。
     * 满员是候补前提：{@code COUNT(registration) ≥ capacity}，非满员返回 409 {@code LECTURE_NOT_FULL}（提示直接报名）。
     * 正常加入 {@code cohort='normal'}、{@code sort_ts = joined_at = now}（ADR-007）；顺序号读时 {@code ROW_NUMBER()} 计算，不落库（规则 12）。
     * {@code DuplicateKeyException} 兜底映射为 {@code DUPLICATE_WAITLIST}（规则 8），唯一约束是并发最后防线（规则 9）。
     */
    @Transactional
    public Integer joinWaitlist(Long lectureId, Long studentId) {
        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行，之后才允许 COUNT / 查重 / 写候补。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        // 锁后取 now：锁等待期间时间可能前进，提前捕获会让 sort_ts 早于实际入队（锁）顺序。
        Instant now = clock.instant();

        // 加入候补窗口与报名一致：reg_open_at ≤ now < reg_deadline；reg_open_at 为空表示发布即开放（无下限）。
        if (lecture.getRegOpenAt() != null && now.isBefore(lecture.getRegOpenAt())) {
            throw new BizException("REG_WINDOW_CLOSED", "报名尚未开始", HttpStatus.CONFLICT);
        }
        if (!now.isBefore(lecture.getRegDeadline())) {
            throw new BizException("REG_WINDOW_CLOSED", "报名已截止", HttpStatus.CONFLICT);
        }

        // 已报名的学生不能同时候补（锁后查报名行），防止同一讲座出现 registered + waitlisted 双占。
        if (registrationMapper.countByLectureAndStudent(lectureId, studentId) > 0) {
            throw new BizException("ALREADY_REGISTERED", "已报名该讲座", HttpStatus.CONFLICT);
        }

        // 满员是加入候补的前提：锁后 COUNT 判断（规则 6），非满员提示直接报名。
        if (registrationMapper.countByLecture(lectureId) < lecture.getCapacity()) {
            throw new BizException("LECTURE_NOT_FULL", "讲座未满，请直接报名", HttpStatus.CONFLICT);
        }

        // 查重优先于写入；唯一约束仍兜底。
        if (waitlistMapper.countByLectureAndStudent(lectureId, studentId) > 0) {
            throw new BizException("DUPLICATE_WAITLIST", "已加入候补", HttpStatus.CONFLICT);
        }

        WaitlistEntry entry = new WaitlistEntry();
        entry.setLectureId(lectureId);
        entry.setStudentId(studentId);
        entry.setCohort("normal");
        entry.setSortTs(now);
        entry.setJoinedAt(now);

        try {
            waitlistMapper.insert(entry);
        } catch (DuplicateKeyException e) {
            throw new BizException("DUPLICATE_WAITLIST", "已加入候补", HttpStatus.CONFLICT);
        }

        return waitlistMapper.findSeqNumber(lectureId, studentId);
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
