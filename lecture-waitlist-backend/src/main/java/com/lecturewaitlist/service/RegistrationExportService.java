package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.Registration;
import com.lecturewaitlist.domain.User;
import com.lecturewaitlist.domain.WaitlistEntry;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.RegistrationMapper;
import com.lecturewaitlist.mapper.UserMapper;
import com.lecturewaitlist.mapper.WaitlistMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 3-2 报名名单导出（FR-13）：纯只读聚合 {@code registration}/{@code waitlist_entry}/{@code user}，
 * 按「报名者（报名时间升序）→ 候补者（读时队列位置升序）」流式写出带 UTF-8 BOM 的 CSV。
 * <p>只读：不加锁、不开事务（规则 2）；导出是近似快照（Design Notes），并发下不承担强一致对账职责。
 * <p>列固定 {@code 学号,姓名,状态,报名时间,候补顺序}；时间一律 UTC→Asia/Shanghai（规则 7/15），
 * 候补顺序为读时队列位置（规则 12，不落库）。
 */
@Service
public class RegistrationExportService {

    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final String CRLF = "\r\n";
    private static final String[] HEADER = {"学号", "姓名", "状态", "报名时间", "候补顺序"};
    private static final String STATUS_REGISTERED = "报名";
    private static final String STATUS_WAITLISTED = "候补";

    private static final DateTimeFormatter SHANGHAI_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    /** 报名者：报名时间升序，id 兜底同一时间戳（与 Mapper 排序同口径）。 */
    private static final Comparator<Registration> REGISTRATION_ORDER =
            Comparator.comparing(Registration::getRegisteredAt, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(Registration::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** 候补者：与读时队列位置 {@code (cohort, sort_ts, id)} 同口径（规则 12/13）。 */
    private static final Comparator<WaitlistEntry> WAITLIST_ORDER =
            Comparator.comparingInt((WaitlistEntry entry) -> "front".equals(entry.getCohort()) ? 0 : 1)
                    .thenComparing(WaitlistEntry::getSortTs, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(WaitlistEntry::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final LectureMapper lectureMapper;
    private final RegistrationMapper registrationMapper;
    private final WaitlistMapper waitlistMapper;
    private final UserMapper userMapper;

    public RegistrationExportService(LectureMapper lectureMapper, RegistrationMapper registrationMapper,
                                     WaitlistMapper waitlistMapper, UserMapper userMapper) {
        this.lectureMapper = lectureMapper;
        this.registrationMapper = registrationMapper;
        this.waitlistMapper = waitlistMapper;
        this.userMapper = userMapper;
    }

    /**
     * 在写响应头前确认讲座存在：不存在抛 404 {@code NOT_FOUND}，
     * 保证 CSV 尚未开始写时仍能返回统一 envelope（Design Notes）。
     */
    public void assertLectureExists(Long lectureId) {
        Lecture lecture = lectureMapper.findById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }
    }

    /**
     * 流式写出该讲座的名单 CSV（BOM + 表头 + 行，CRLF 分隔）。不关闭 {@code out}，由容器负责。
     * 调用前须先 {@link #assertLectureExists(Long)}，避免开始写后无法再返回 JSON 错误。
     */
    public void writeCsv(Long lectureId, OutputStream out) throws IOException {
        List<Registration> registrations = new ArrayList<>(registrationMapper.findByLectureOrdered(lectureId));
        registrations.sort(REGISTRATION_ORDER);
        List<WaitlistEntry> waitlist = new ArrayList<>(waitlistMapper.findByLectureOrdered(lectureId));
        waitlist.sort(WAITLIST_ORDER);

        Map<Long, User> users = loadUsers(registrations, waitlist);

        out.write(UTF8_BOM);
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writeRow(writer, HEADER);

        for (Registration registration : registrations) {
            User user = userOf(users, registration.getStudentId());
            writeRow(writer, new String[]{
                    usernameOf(user),
                    nameOf(user),
                    STATUS_REGISTERED,
                    formatInstant(registration.getRegisteredAt()),
                    ""
            });
        }

        int seq = 0;
        for (WaitlistEntry entry : waitlist) {
            seq++;
            User user = userOf(users, entry.getStudentId());
            writeRow(writer, new String[]{
                    usernameOf(user),
                    nameOf(user),
                    STATUS_WAITLISTED,
                    "",
                    String.valueOf(seq)
            });
        }

        writer.flush();
    }

    private Map<Long, User> loadUsers(List<Registration> registrations, List<WaitlistEntry> waitlist) {
        List<Long> ids = new ArrayList<>();
        for (Registration registration : registrations) {
            if (registration.getStudentId() != null) {
                ids.add(registration.getStudentId());
            }
        }
        for (WaitlistEntry entry : waitlist) {
            if (entry.getStudentId() != null) {
                ids.add(entry.getStudentId());
            }
        }
        List<Long> distinctIds = ids.stream().distinct().toList();
        Map<Long, User> byId = new LinkedHashMap<>();
        if (distinctIds.isEmpty()) {
            return byId;
        }
        for (User user : userMapper.findByIds(distinctIds)) {
            byId.put(user.getId(), user);
        }
        return byId;
    }

    private static User userOf(Map<Long, User> users, Long studentId) {
        return studentId == null ? null : users.get(studentId);
    }

    private static String usernameOf(User user) {
        return user == null ? "" : Objects.toString(user.getUsername(), "");
    }

    private static String nameOf(User user) {
        return user == null ? "" : Objects.toString(user.getName(), "");
    }

    private static String formatInstant(Instant instant) {
        return instant == null ? "" : SHANGHAI_TIME.format(instant);
    }

    private static void writeRow(BufferedWriter writer, String[] fields) throws IOException {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                writer.write(',');
            }
            writer.write(escape(fields[i]));
        }
        writer.write(CRLF);
    }

    /**
     * 先防 Excel 公式注入（首字符 {@code = + - @} 前置单引号），再按需加双引号转义（规则：先防注入，再按需加引号）。
     */
    private static String escape(String value) {
        String sanitized = sanitize(value);
        if (sanitized.indexOf(',') >= 0 || sanitized.indexOf('"') >= 0
                || sanitized.indexOf('\r') >= 0 || sanitized.indexOf('\n') >= 0) {
            return '"' + sanitized.replace("\"", "\"\"") + '"';
        }
        return sanitized;
    }

    private static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@') {
            return "'" + value;
        }
        return value;
    }
}
