package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.controller.CreateLectureRequest;
import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import com.lecturewaitlist.domain.Notification;
import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.domain.ResizeCapacityResult;
import com.lecturewaitlist.domain.User;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.NotificationMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 发布讲座（1-1）：校验业务规则，派生 {@code reg_deadline = start_at − 30min}，
 * 以注入的 {@link Clock}（UTC）写 {@code created_at}，insert 并返回。
 * 列表（1-2）：只读查未结束讲座，余量由 SQL 派生，状态读时按 {@code start_at}/{@code end_at} 派生（ADR-011）。
 * 报名（1-3）：写事务第一步锁 {@code lecture} 行后校验窗口/查重/容量，再写 {@code registration}。
 * 取消报名（1-4）：写事务第一步锁 {@code lecture} 行后校验窗口，硬删除该学生的 {@code registration} 行释放名额。
 * 加入候补（2-1）：写事务第一步锁 {@code lecture} 行后校验窗口/满员/查重，再写 {@code waitlist_entry} 并返回读时顺序号。
 * 取消触发补位（2-2）：取消同一事务内写 cancel 审计并调用唯一补位入口 {@link #promoteOne(Lecture, Instant)}，
 * 锁候补队首、原子消费后写 promoted 报名 + 补位通知 + promote 审计；{@code register()} 拒绝已候补学生直报。
 * 补位幂等与孤儿自愈（2-3）：{@link #promoteOne(Lecture, Instant)} 锁内先做「无空位即返回」守卫，
 * 队首已报名时删除脏候补行并取下一位；{@link #cancelRegistration(Long, Long)} 补位前删除取消者自己的脏候补行。
 * 退出候补与截止清空（2-4）：{@link #leaveWaitlist(Long, Long)} 锁行、校验窗口、删该学生候补行并写 leave 审计，
 * 不产生空位、不触发补位；{@link #clearExpiredWaitlist(Long)} 逐场锁行，先删候补行、再逐行写「未入选」通知与 clear 审计。
 * 名额转让：{@link #transferRegistration(Long, Long, String)} 锁行后校验窗口与受让人资格，删除转让人报名并写入
 * 受让人 {@code source='transfer'} 报名，不触发补位，双方通知 + transfer 审计同事务。
 * 规则 2：写操作在 {@code @Transactional} 内完成；规则 19：时间经 {@link Clock}，禁止直接 now()。
 */
@Service
public class LectureService {

    private static final Duration REG_DEADLINE_BEFORE_START = Duration.ofMinutes(30);
    private static final Duration MIN_REG_WINDOW = Duration.ofMinutes(30);
    private static final Duration CAPACITY_WINDOW_BEFORE_START = Duration.ofMinutes(60);
    private static final String STATUS_PUBLISHED = "已发布";
    private static final String STATUS_STARTED = "已开始";
    private static final String SOURCE_PROMOTED = "promoted";
    private static final String COHORT_FRONT = "front";
    private static final String ACTION_CANCEL = "cancel";
    private static final String ACTION_PROMOTE = "promote";
    private static final String ACTION_LEAVE = "leave";
    private static final String ACTION_CLEAR = "clear";
    private static final String ACTION_JOIN = "join";
    private static final String ACTION_PUBLISH = "publish";
    private static final String ACTION_REGISTER = "register";
    private static final String ACTION_RESIZE = "resize";
    private static final String ACTION_TRANSFER = "transfer";
    private static final String SOURCE_TRANSFER = "transfer";
    private static final String ROLE_STUDENT = "student";
    private static final String ACTOR_TYPE_USER = "user";
    private static final String ACTOR_TYPE_SYSTEM = "system";

    private final LectureMapper lectureMapper;
    private final RegistrationMapper registrationMapper;
    private final WaitlistMapper waitlistMapper;
    private final NotificationMapper notificationMapper;
    private final UserMapper userMapper;
    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public LectureService(LectureMapper lectureMapper, RegistrationMapper registrationMapper,
                          WaitlistMapper waitlistMapper, NotificationMapper notificationMapper,
                          UserMapper userMapper, AuditLogMapper auditLogMapper,
                          ObjectMapper objectMapper, Clock clock) {
        this.lectureMapper = lectureMapper;
        this.registrationMapper = registrationMapper;
        this.waitlistMapper = waitlistMapper;
        this.notificationMapper = notificationMapper;
        this.userMapper = userMapper;
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public Lecture create(Long actorId, CreateLectureRequest request) {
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

        // 3-3 发布留痕：与 lecture 写入同事务（规则 10），actor = 发布管理员，after = 讲座快照。
        AuditLog publishAudit = new AuditLog();
        publishAudit.setActorId(actorId);
        publishAudit.setActorType(ACTOR_TYPE_USER);
        publishAudit.setLectureId(lecture.getId());
        publishAudit.setAction(ACTION_PUBLISH);
        publishAudit.setAfter(toJson(lectureSnapshot(lecture)));
        publishAudit.setCreatedAt(now);
        auditLogMapper.insert(publishAudit);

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

        // 2-2 互斥：已在候补的学生不能直接报名，否则会留下卡队首的孤儿候补行（补位时唯一键冲突）。
        if (waitlistMapper.countByLectureAndStudent(lectureId, studentId) > 0) {
            throw new BizException("DUPLICATE_WAITLIST", "已加入候补，无法直接报名", HttpStatus.CONFLICT);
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

        // 3-3 报名留痕：与 registration 写入同事务（规则 10），actor = 报名学生，after = 报名行快照。
        AuditLog registerAudit = new AuditLog();
        registerAudit.setActorId(studentId);
        registerAudit.setActorType(ACTOR_TYPE_USER);
        registerAudit.setLectureId(lectureId);
        registerAudit.setAction(ACTION_REGISTER);
        registerAudit.setAfter(toJson(registrationSnapshot(registration)));
        registerAudit.setCreatedAt(now);
        auditLogMapper.insert(registerAudit);
    }

    /**
     * 取消报名（1-4 + 2-2 + 2-3）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才校验窗口、硬删除该学生的报名行（ADR-004）。
     * 删 0 行 = 未报名 → 404；讲座不存在（锁行返回空）→ 404；窗口外 → 409 {@code REG_WINDOW_CLOSED}。
     * 删行成功后在同一事务内删除取消者自己的脏候补行（互斥不变量：避免其作为队首被立即补回），写 cancel 审计，
     * 再调用 {@link #promoteOne(Lecture, Instant)}：有候补者则队首补为 {@code promoted}（报名总数不变），
     * 无候补者仅释放名额；审计/通知失败整体回滚（规则 10/ADR-009）。孤儿清理不写通知/审计。
     */
    @Transactional
    public void cancelRegistration(Long lectureId, Long studentId) {
        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        // 锁后取 now：补位报名的 registered_at 与通知/审计时间以实际持锁时刻为准。
        Instant now = clock.instant();

        // 取消窗口与报名一致：reg_open_at ≤ now < reg_deadline；reg_open_at 为空表示发布即开放（无下限）。
        if (lecture.getRegOpenAt() != null && now.isBefore(lecture.getRegOpenAt())) {
            throw new BizException("REG_WINDOW_CLOSED", "取消报名尚未开始", HttpStatus.CONFLICT);
        }
        if (!now.isBefore(lecture.getRegDeadline())) {
            throw new BizException("REG_WINDOW_CLOSED", "取消报名已截止", HttpStatus.CONFLICT);
        }

        Registration canceled = registrationMapper.findByLectureAndStudent(lectureId, studentId);
        if (canceled == null) {
            throw new BizException("NOT_FOUND", "未报名该讲座", HttpStatus.NOT_FOUND);
        }

        int deleted = registrationMapper.deleteByLectureAndStudent(lectureId, studentId);
        if (deleted == 0) {
            throw new BizException("NOT_FOUND", "未报名该讲座", HttpStatus.NOT_FOUND);
        }

        // 2-3 互斥不变量：报名已删，取消者若还残留脏候补行（历史上「既报名又候补」），补位前先删除，
        // 否则其可能在队首被立即补回（自补），取消形同无效。影响行数 0 表示无脏行，属正常。
        waitlistMapper.deleteByLectureAndStudent(lectureId, studentId);

        // 取消审计与取消同事务：actor = 取消学生，before = 被删报名行整行快照。
        Map<String, Object> cancelBefore = new LinkedHashMap<>();
        cancelBefore.put("id", canceled.getId());
        cancelBefore.put("lectureId", canceled.getLectureId());
        cancelBefore.put("studentId", canceled.getStudentId());
        cancelBefore.put("source", canceled.getSource());
        cancelBefore.put("registeredAt", canceled.getRegisteredAt() == null
                ? null : canceled.getRegisteredAt().toString());
        cancelBefore.put("firstEnteredAt", canceled.getFirstEnteredAt() == null
                ? null : canceled.getFirstEnteredAt().toString());
        AuditLog cancelAudit = new AuditLog();
        cancelAudit.setActorId(studentId);
        cancelAudit.setActorType(ACTOR_TYPE_USER);
        cancelAudit.setLectureId(lectureId);
        cancelAudit.setAction(ACTION_CANCEL);
        cancelAudit.setBefore(toJson(cancelBefore));
        cancelAudit.setCreatedAt(now);
        auditLogMapper.insert(cancelAudit);

        promoteOne(lecture, now);
    }

    /**
     * 报名名额转让：已报名的学生把名额转给另一名同学。
     * 写事务第一步锁 {@code lecture} 行（规则 3/17），锁后校验窗口、转让人报名、受让人资格。
     * 报名截止后（{@code now ≥ reg_deadline}）与报名开始前一律 409 {@code REG_WINDOW_CLOSED}；
     * 转让人未报名 404 {@code NOT_FOUND}；受让人不存在/非学生 404 {@code TARGET_NOT_FOUND}；
     * 转给自己 422 {@code INVALID_TRANSFER_TARGET}；受让人已报名 409 {@code TARGET_ALREADY_REGISTERED}；
     * 受让人已在本场候补队列 409 {@code TARGET_WAITLISTED}。
     * <p>转让不产生空位：删除转让人报名行后直接为受让人写一条 {@code source='transfer'} 报名行
     * （{@code registered_at = first_entered_at = now}），不调用 {@link #promoteOne(Lecture, Instant)}，候补队列不变。
     * 双方各写一条站内通知；审计 {@code action='transfer'}、{@code before}=转让人报名快照、
     * {@code after}=受让人报名快照 + 转让人身份，全部与业务写入同事务（规则 10/ADR-009）。
     */
    @Transactional
    public void transferRegistration(Long lectureId, Long fromStudentId, String targetUsername) {
        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        Instant now = clock.instant();

        // 转让窗口与报名一致：reg_open_at ≤ now < reg_deadline；截止后禁止转让。
        if (lecture.getRegOpenAt() != null && now.isBefore(lecture.getRegOpenAt())) {
            throw new BizException("REG_WINDOW_CLOSED", "报名尚未开始，无法转让名额", HttpStatus.CONFLICT);
        }
        if (!now.isBefore(lecture.getRegDeadline())) {
            throw new BizException("REG_WINDOW_CLOSED", "报名已截止，无法转让名额", HttpStatus.CONFLICT);
        }

        Registration transferOut = registrationMapper.findByLectureAndStudent(lectureId, fromStudentId);
        if (transferOut == null) {
            throw new BizException("NOT_FOUND", "未报名该讲座", HttpStatus.NOT_FOUND);
        }

        String username = targetUsername == null ? "" : targetUsername.trim();
        if (username.isEmpty()) {
            throw new BizException("VALIDATION_ERROR", "请输入受让同学学号", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        User target = userMapper.findByUsername(username);
        if (target == null || !ROLE_STUDENT.equals(target.getRole())) {
            throw new BizException("TARGET_NOT_FOUND", "受让同学不存在", HttpStatus.NOT_FOUND);
        }
        if (target.getId().equals(fromStudentId)) {
            throw new BizException("INVALID_TRANSFER_TARGET", "不能将名额转让给自己", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (registrationMapper.countByLectureAndStudent(lectureId, target.getId()) > 0) {
            throw new BizException("TARGET_ALREADY_REGISTERED", "该同学已报名本讲座", HttpStatus.CONFLICT);
        }
        if (waitlistMapper.countByLectureAndStudent(lectureId, target.getId()) > 0) {
            throw new BizException("TARGET_WAITLISTED", "该同学已在本场候补队列中", HttpStatus.CONFLICT);
        }

        if (registrationMapper.deleteByLectureAndStudent(lectureId, fromStudentId) == 0) {
            throw new BizException("NOT_FOUND", "未报名该讲座", HttpStatus.NOT_FOUND);
        }

        Registration transferIn = new Registration();
        transferIn.setLectureId(lectureId);
        transferIn.setStudentId(target.getId());
        transferIn.setSource(SOURCE_TRANSFER);
        transferIn.setRegisteredAt(now);
        transferIn.setFirstEnteredAt(now);
        try {
            registrationMapper.insert(transferIn);
        } catch (DuplicateKeyException e) {
            throw new BizException("TARGET_ALREADY_REGISTERED", "该同学已报名本讲座", HttpStatus.CONFLICT);
        }

        User sender = userMapper.findById(fromStudentId);

        Notification senderNotification = new Notification();
        senderNotification.setUserId(fromStudentId);
        senderNotification.setText("您已将《" + lecture.getTitle() + "》的报名名额转让给 "
                + target.getName() + "（" + target.getUsername() + "）");
        senderNotification.setIsRead(false);
        senderNotification.setCreatedAt(now);
        notificationMapper.insert(senderNotification);

        Notification targetNotification = new Notification();
        targetNotification.setUserId(target.getId());
        targetNotification.setText("您已接收 " + sender.getName() + "（" + sender.getUsername()
                + "）转让的《" + lecture.getTitle() + "》报名名额，报名成功");
        targetNotification.setIsRead(false);
        targetNotification.setCreatedAt(now);
        notificationMapper.insert(targetNotification);

        Map<String, Object> after = registrationSnapshot(transferIn);
        after.put("fromStudentId", fromStudentId);
        after.put("fromStudentUsername", sender.getUsername());
        after.put("fromStudentName", sender.getName());

        AuditLog transferAudit = new AuditLog();
        transferAudit.setActorId(fromStudentId);
        transferAudit.setActorType(ACTOR_TYPE_USER);
        transferAudit.setLectureId(lectureId);
        transferAudit.setAction(ACTION_TRANSFER);
        transferAudit.setBefore(toJson(registrationSnapshot(transferOut)));
        transferAudit.setAfter(toJson(after));
        transferAudit.setCreatedAt(now);
        auditLogMapper.insert(transferAudit);
    }

    /**
     * 调整容量（3-1，FR-12）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才读计数、改容量、补位/移入。
     * 窗口 {@code [created_at, start_at − 60min]}：{@code now > start_at − 60min} 一律 409 {@code CAPACITY_WINDOW_CLOSED}；
     * 讲座不存在 → 404 {@code NOT_FOUND}；容量不变 → 200 no-op（不改库、不补位、不写审计）。
     * <p>扩容：先 {@code UPDATE lecture.capacity} 并同步内存对象，再循环唯一补位入口 {@link #promoteOne(Lecture, Instant)}
     * 直至无空位或无候补（规则 5，禁止另写补位逻辑）。
     * <p>缩容：仅当 {@code newCapacity < 当前报名数} 时，按 {@code registered_at DESC, id DESC} 取超员行，
     * 删除报名行并插入 {@code cohort='front'}、{@code sort_ts=first_entered_at}、{@code joined_at=now} 的候补行
     * （ADR-007/规则 13），不触发补位；每个移出者同事务写「转入候补队列」通知。
     * <p>{@code resize} 审计与业务同事务（规则 10）：{@code actor_type='user'}、{@code actor_id=管理员}，
     * {@code before/after} 含容量与报名/候补计数，{@code after.moved} 供 2-5 回放配对。
     */
    @Transactional
    public ResizeCapacityResult resizeCapacity(Long actorId, Long lectureId, int newCapacity) {
        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行，之后才允许 COUNT / 改容量。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        // 锁后取 now：窗口判定以实际持锁时刻为准（规则 7/19）。
        Instant now = clock.instant();
        if (now.isAfter(lecture.getStartAt().minus(CAPACITY_WINDOW_BEFORE_START))) {
            throw new BizException("CAPACITY_WINDOW_CLOSED", "容量调整已截止（开始前 60 分钟）", HttpStatus.CONFLICT);
        }

        int previousCapacity = lecture.getCapacity();
        int beforeRegistered = registrationMapper.countByLecture(lectureId);
        int beforeWaitlisted = waitlistMapper.countByLecture(lectureId);

        // 容量不变：no-op，不改库、不补位、不写审计（重复提交不产生噪音）。
        if (newCapacity == previousCapacity) {
            return new ResizeCapacityResult(lectureId, previousCapacity, previousCapacity,
                    beforeRegistered, beforeWaitlisted, 0, 0);
        }

        lectureMapper.updateCapacity(lectureId, newCapacity);
        lecture.setCapacity(newCapacity);

        List<Map<String, Object>> moved = new ArrayList<>();
        int promotedCount = 0;
        if (newCapacity > previousCapacity) {
            // 扩容：复用唯一补位入口，按候补队列顺序补到无空位或无候补为止。
            while (promoteOne(lecture, now)) {
                promotedCount++;
            }
        } else {
            // 缩容：后报名者先移出，整体转入 front 队首，内部按 first_entered_at 排序（规则 13）。
            int excess = beforeRegistered - newCapacity;
            if (excess > 0) {
                for (Registration registration : registrationMapper.findLatestByLecture(lectureId, excess)) {
                    if (registrationMapper.deleteByIdAndLecture(registration.getId(), lectureId) != 1) {
                        continue;
                    }

                    WaitlistEntry entry = new WaitlistEntry();
                    entry.setLectureId(lectureId);
                    entry.setStudentId(registration.getStudentId());
                    entry.setCohort(COHORT_FRONT);
                    entry.setSortTs(registration.getFirstEnteredAt());
                    entry.setJoinedAt(now);
                    waitlistMapper.insert(entry);

                    Notification notification = new Notification();
                    notification.setUserId(registration.getStudentId());
                    notification.setText("讲座容量调整，您的报名已转入候补队列");
                    notification.setIsRead(false);
                    notification.setCreatedAt(now);
                    notificationMapper.insert(notification);

                    moved.add(movedSnapshot(registration, entry));
                }
            }
        }

        int afterRegistered = registrationMapper.countByLecture(lectureId);
        int afterWaitlisted = waitlistMapper.countByLecture(lectureId);

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("capacity", previousCapacity);
        before.put("registeredCount", beforeRegistered);
        before.put("waitlistedCount", beforeWaitlisted);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("capacity", newCapacity);
        after.put("registeredCount", afterRegistered);
        after.put("waitlistedCount", afterWaitlisted);
        after.put("promotedCount", promotedCount);
        after.put("moved", moved);

        AuditLog resizeAudit = new AuditLog();
        resizeAudit.setActorId(actorId);
        resizeAudit.setActorType(ACTOR_TYPE_USER);
        resizeAudit.setLectureId(lectureId);
        resizeAudit.setAction(ACTION_RESIZE);
        resizeAudit.setBefore(toJson(before));
        resizeAudit.setAfter(toJson(after));
        resizeAudit.setCreatedAt(now);
        auditLogMapper.insert(resizeAudit);

        return new ResizeCapacityResult(lectureId, previousCapacity, newCapacity,
                afterRegistered, afterWaitlisted, promotedCount, moved.size());
    }

    private Map<String, Object> movedSnapshot(Registration registration, WaitlistEntry entry) {
        // 3-1 缩容移入快照：waitlistEntryId 供 2-5 与后续 promote/leave/clear 事件配对（ADR-007）。
        Map<String, Object> moved = new LinkedHashMap<>();
        moved.put("studentId", registration.getStudentId());
        moved.put("registrationId", registration.getId());
        moved.put("waitlistEntryId", entry.getId());
        moved.put("sortTs", entry.getSortTs() == null ? null : entry.getSortTs().toString());
        moved.put("joinedAt", entry.getJoinedAt() == null ? null : entry.getJoinedAt().toString());
        return moved;
    }

    /**
     * 唯一补位入口（2-2/2-3，规则 4/5）：锁内先做空位幂等守卫，再取候补队首并原子消费，成功则写
     * promoted 报名 + 补位通知 + promote 审计。
     * <strong>不加 {@code @Transactional}</strong>：必须加入调用方事务（此时调用方已持有 {@code lecture} 行锁），
     * 取消与 3-1 扩容复用同一方法。
     * <p>2-3 幂等守卫：{@code COUNT(registration) ≥ capacity} 说明当前没有真实空位（重复触发/重试/扩容重放），
     * 直接返回 {@code false}，不取向、不消费、不写任何行；锁内派生计数是权威有效数（规则 6/ADR-004）。
     * <p>2-3 孤儿自愈：队首学生若已有 registration（历史遗留「已报名且仍在候补」脏行），先删除该候补行
     * （影响行数 ≠ 1 返回 {@code false}），继续取新队首，使唯一约束不会被撞上、队首不再永久卡住；清理不写通知/审计。
     * <p>每次调用最多补 1 人；无候补、原子消费影响行数 ≠ 1 时返回 {@code false}，不 INSERT（规则 18）；
     * 成功补入返回 {@code true}（3-1 扩容据此判断是否补到人）。
     * 补位报名 {@code source='promoted'}、{@code registered_at=now}、{@code first_entered_at=候补行 sort_ts}（ADR-004/007）。
     */
    public boolean promoteOne(Lecture lecture, Instant now) {
        Long lectureId = lecture.getId();

        // 2-3 幂等守卫：锁内派生计数已达容量 = 没有真实空位，重复触发直接返回，不消费、不写行。
        if (registrationMapper.countByLecture(lectureId) >= lecture.getCapacity()) {
            return false;
        }

        // 每次调用最多补 1 人；孤儿队首删除后继续取新队首（每次删除使队列前进，有限循环）。
        while (true) {
            WaitlistEntry head = waitlistMapper.selectHeadForUpdate(lectureId);
            if (head == null) {
                return false;
            }

            // 2-3 孤儿自愈：队首已报名却仍在候补，删脏行后取下一位，避免 INSERT 撞唯一约束、队首永久卡住。
            if (registrationMapper.countByLectureAndStudent(lectureId, head.getStudentId()) > 0) {
                if (waitlistMapper.deleteByIdAndLecture(head.getId(), lectureId) != 1) {
                    return false;
                }
                continue;
            }

            if (waitlistMapper.deleteByIdAndLecture(head.getId(), lectureId) != 1) {
                return false;
            }

            Registration registration = new Registration();
            registration.setLectureId(lectureId);
            registration.setStudentId(head.getStudentId());
            registration.setSource(SOURCE_PROMOTED);
            registration.setRegisteredAt(now);
            registration.setFirstEnteredAt(head.getSortTs());
            registrationMapper.insert(registration);

            Notification notification = new Notification();
            notification.setUserId(head.getStudentId());
            notification.setText("您已补位成功：《" + lecture.getTitle() + "》");
            notification.setIsRead(false);
            notification.setCreatedAt(now);
            notificationMapper.insert(notification);

            Map<String, Object> waitlistBefore = waitlistSnapshot(head);

            Map<String, Object> registrationAfter = new LinkedHashMap<>();
            registrationAfter.put("id", registration.getId());
            registrationAfter.put("lectureId", registration.getLectureId());
            registrationAfter.put("studentId", registration.getStudentId());
            registrationAfter.put("source", registration.getSource());
            registrationAfter.put("registeredAt", registration.getRegisteredAt() == null
                    ? null : registration.getRegisteredAt().toString());
            registrationAfter.put("firstEnteredAt", registration.getFirstEnteredAt() == null
                    ? null : registration.getFirstEnteredAt().toString());

            AuditLog promoteAudit = new AuditLog();
            promoteAudit.setActorId(null);
            promoteAudit.setActorType(ACTOR_TYPE_SYSTEM);
            promoteAudit.setLectureId(lectureId);
            promoteAudit.setAction(ACTION_PROMOTE);
            promoteAudit.setSeq(1);
            promoteAudit.setCohort(head.getCohort());
            promoteAudit.setSortTs(head.getSortTs());
            promoteAudit.setBefore(toJson(waitlistBefore));
            promoteAudit.setAfter(toJson(registrationAfter));
            promoteAudit.setCreatedAt(now);
            auditLogMapper.insert(promoteAudit);
            return true;
        }
    }

    /**
     * 加入候补（2-1）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才校验窗口、已报名、满员、查重、写行。
     * 满员是候补前提：{@code COUNT(registration) ≥ capacity}，非满员返回 409 {@code LECTURE_NOT_FULL}（提示直接报名）。
     * 正常加入 {@code cohort='normal'}、{@code sort_ts = joined_at = now}（ADR-007）；顺序号读时 {@code ROW_NUMBER()} 计算，不落库（规则 12）。
     * <p>2-5 加入留痕：{@code audit_log} 写 {@code action='join'}、{@code actor_type='user'}、{@code actor_id=学生}、
     * {@code seq=写入后顺序号}、{@code cohort}/{@code sort_ts}、{@code after}=候补行 JSON（含行 id），与写入同事务（规则 10）；
     * 不写 {@code before}。候补顺序审计据此把队列还原到任意时点。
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

        // 2-5 加入留痕与写入同事务：seq 取写入后读时顺序号，after=候补行整行快照（含行 id，供回放配对增删）。
        Integer seq = waitlistMapper.findSeqNumber(lectureId, studentId);
        AuditLog joinAudit = new AuditLog();
        joinAudit.setActorId(studentId);
        joinAudit.setActorType(ACTOR_TYPE_USER);
        joinAudit.setLectureId(lectureId);
        joinAudit.setAction(ACTION_JOIN);
        joinAudit.setSeq(seq);
        joinAudit.setCohort(entry.getCohort());
        joinAudit.setSortTs(entry.getSortTs());
        joinAudit.setAfter(toJson(waitlistSnapshot(entry)));
        joinAudit.setCreatedAt(now);
        auditLogMapper.insert(joinAudit);

        return seq;
    }

    /**
     * 退出候补（2-4，FR-10）。写事务第一步锁 {@code lecture} 行（规则 3/17），锁后才校验窗口、取快照、删行、写审计。
     * 窗口与报名一致：{@code reg_open_at ≤ now < reg_deadline}；窗口外 409 {@code REG_WINDOW_CLOSED}。
     * 讲座不存在或未候补 → 404 {@code NOT_FOUND}，不写任何行。
     * <p>退出只硬删除该学生的候补行（ADR-004）：不写通知、不调 {@link #promoteOne(Lecture, Instant)}、报名数不变——
     * 退出不产生空位，补位唯一入口仍只有取消报名/扩容触发的 {@code promoteOne()}。
     * 审计与删除同事务（规则 10）：{@code action='leave'}、{@code actor_type='user'}、{@code actor_id=学生}、
     * {@code seq=删除前顺序号}（2-5 按 seq/cohort/sort_ts 还原队列）、{@code before}=候补行整行 JSON。
     */
    @Transactional
    public void leaveWaitlist(Long lectureId, Long studentId) {
        // 规则 3/17：写事务第一条 SQL 必须是 FOR UPDATE 锁 lecture 行。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        // 锁后取 now：锁等待期间时间可能前进，窗口判定以实际持锁时刻为准（规则 7/19）。
        Instant now = clock.instant();

        // 退出窗口与报名一致：reg_open_at ≤ now < reg_deadline；reg_open_at 为空表示发布即开放（无下限）。
        if (lecture.getRegOpenAt() != null && now.isBefore(lecture.getRegOpenAt())) {
            throw new BizException("REG_WINDOW_CLOSED", "退出候补尚未开始", HttpStatus.CONFLICT);
        }
        if (!now.isBefore(lecture.getRegDeadline())) {
            throw new BizException("REG_WINDOW_CLOSED", "退出候补已截止", HttpStatus.CONFLICT);
        }

        WaitlistEntry entry = waitlistMapper.findByLectureAndStudent(lectureId, studentId);
        if (entry == null) {
            throw new BizException("NOT_FOUND", "未加入候补", HttpStatus.NOT_FOUND);
        }

        // seq 必须在删除前计算：删除后队列中已无该行，无法还原退出时的位置（2-5 追溯口径）。
        Integer seq = waitlistMapper.findSeqNumber(lectureId, studentId);
        if (waitlistMapper.deleteByLectureAndStudent(lectureId, studentId) == 0) {
            throw new BizException("NOT_FOUND", "未加入候补", HttpStatus.NOT_FOUND);
        }

        // 退出审计与删除同事务：actor = 退出学生，before = 被删候补行整行快照。
        AuditLog leaveAudit = new AuditLog();
        leaveAudit.setActorId(studentId);
        leaveAudit.setActorType(ACTOR_TYPE_USER);
        leaveAudit.setLectureId(lectureId);
        leaveAudit.setAction(ACTION_LEAVE);
        leaveAudit.setSeq(seq);
        leaveAudit.setCohort(entry.getCohort());
        leaveAudit.setSortTs(entry.getSortTs());
        leaveAudit.setBefore(toJson(waitlistSnapshot(entry)));
        leaveAudit.setCreatedAt(now);
        auditLogMapper.insert(leaveAudit);
    }

    /**
     * 清空某场已过报名截止的候补队列（2-4，规则 16/ADR-011）。由 {@code WaitlistClearScheduler} 逐场调用，
     * 每场一个独立事务；本方法第一步 {@code FOR UPDATE} 锁 {@code lecture} 行（规则 3/17）。
     * <p>锁行后讲座已不存在、或 {@code now} 尚未严格晚于 {@code reg_deadline}（扫描结果已过期）→ 跳过，不删不写。
     * 取候补行按 {@code (cohort, sort_ts, id)} 排序（与读时顺序号同口径），先 {@code DELETE} 全量行，
     * 影响行数为 0 直接跳过（幂等：重复轮次无副作用）。
     * <p>删行后逐行写通知 {@code 候补已清空：《title》（未入选）}（{@code is_read=false}）与 {@code action='clear'} 审计
     * （{@code actor_type='system'}、{@code actor_id=null}、{@code seq=队列序号}），全部与删除同事务（规则 10/ADR-009）。
     * 若该行学生同时已有 {@code registration}（历史脏行），仍删行并写审计，但不发「未入选」通知。
     *
     * @return 是否清空了候补行（{@code false} = 讲座不存在/未到期/已无候补行）
     */
    @Transactional
    public boolean clearExpiredWaitlist(Long lectureId) {
        // 规则 3/17：每场清空的第一条 SQL 必须是 FOR UPDATE 锁 lecture 行。
        Lecture lecture = lectureMapper.lockLectureById(lectureId);
        if (lecture == null) {
            return false;
        }

        // 锁后取 now：扫描与清空之间截止时间可能被改、时钟可能前进；未严格过截止则跳过。
        Instant now = clock.instant();
        if (!now.isAfter(lecture.getRegDeadline())) {
            return false;
        }

        // 先取快照（按读时顺序号口径排序），删除后仍能逐行还原清空时刻的队列顺序（2-5）。
        List<WaitlistEntry> entries = waitlistMapper.findByLectureOrdered(lectureId);
        if (entries.isEmpty()) {
            return false;
        }

        // 规则 16：先 DELETE，影响行数为 0 说明已被其他轮次清空，幂等跳过。
        if (waitlistMapper.deleteByLecture(lectureId) == 0) {
            return false;
        }

        int seq = 0;
        for (WaitlistEntry entry : entries) {
            seq++;

            // 历史脏行（学生同时已报名）：仍删行/写审计，但不发「未入选」通知，避免误导。
            boolean alreadyRegistered =
                    registrationMapper.countByLectureAndStudent(lectureId, entry.getStudentId()) > 0;
            if (!alreadyRegistered) {
                Notification notification = new Notification();
                notification.setUserId(entry.getStudentId());
                notification.setText("候补已清空：《" + lecture.getTitle() + "》（未入选）");
                notification.setIsRead(false);
                notification.setCreatedAt(now);
                notificationMapper.insert(notification);
            }

            AuditLog clearAudit = new AuditLog();
            clearAudit.setActorId(null);
            clearAudit.setActorType(ACTOR_TYPE_SYSTEM);
            clearAudit.setLectureId(lectureId);
            clearAudit.setAction(ACTION_CLEAR);
            clearAudit.setSeq(seq);
            clearAudit.setCohort(entry.getCohort());
            clearAudit.setSortTs(entry.getSortTs());
            clearAudit.setBefore(toJson(waitlistSnapshot(entry)));
            clearAudit.setCreatedAt(now);
            auditLogMapper.insert(clearAudit);
        }
        return true;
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

    private Map<String, Object> lectureSnapshot(Lecture lecture) {
        // 3-3 publish 审计快照：3.1 容量调整等后续故事可据此对照 lecture 变更历史。
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", lecture.getId());
        snapshot.put("title", lecture.getTitle());
        snapshot.put("startAt", lecture.getStartAt() == null ? null : lecture.getStartAt().toString());
        snapshot.put("endAt", lecture.getEndAt() == null ? null : lecture.getEndAt().toString());
        snapshot.put("capacity", lecture.getCapacity());
        snapshot.put("regOpenAt", lecture.getRegOpenAt() == null ? null : lecture.getRegOpenAt().toString());
        snapshot.put("regDeadline", lecture.getRegDeadline() == null ? null : lecture.getRegDeadline().toString());
        snapshot.put("location", lecture.getLocation());
        snapshot.put("speaker", lecture.getSpeaker());
        snapshot.put("type", lecture.getType());
        snapshot.put("createdAt", lecture.getCreatedAt() == null ? null : lecture.getCreatedAt().toString());
        return snapshot;
    }

    private Map<String, Object> registrationSnapshot(Registration registration) {
        // 3-3 register 审计快照：与 cancel/promote 的报名行 JSON 口径一致（硬删除后靠 before/after 还原）。
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", registration.getId());
        snapshot.put("lectureId", registration.getLectureId());
        snapshot.put("studentId", registration.getStudentId());
        snapshot.put("source", registration.getSource());
        snapshot.put("registeredAt", registration.getRegisteredAt() == null
                ? null : registration.getRegisteredAt().toString());
        snapshot.put("firstEnteredAt", registration.getFirstEnteredAt() == null
                ? null : registration.getFirstEnteredAt().toString());
        return snapshot;
    }

    private Map<String, Object> waitlistSnapshot(WaitlistEntry entry) {
        // audit_log 无 student_id 列，硬删除后只能靠 before JSON 还原「谁在何时处于队列何处」（2-5 追溯口径）。
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("id", entry.getId());
        before.put("lectureId", entry.getLectureId());
        before.put("studentId", entry.getStudentId());
        before.put("cohort", entry.getCohort());
        before.put("sortTs", entry.getSortTs() == null ? null : entry.getSortTs().toString());
        before.put("joinedAt", entry.getJoinedAt() == null ? null : entry.getJoinedAt().toString());
        return before;
    }

    private String toJson(Map<String, Object> snapshot) {
        // audit_log 无 student_id 列，硬删除后只能靠 before/after JSON 还原「谁被补入」（2-5 追溯口径）。
        return objectMapper.writeValueAsString(snapshot);
    }
}
