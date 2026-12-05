package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.User;
import com.lecturewaitlist.domain.WaitlistOrderEntry;
import com.lecturewaitlist.domain.WaitlistOrderView;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import com.lecturewaitlist.mapper.UserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 2-5 候补顺序审计：纯只读回放 {@code audit_log}，还原某讲座在任意时点的候补队列（FR-11/NFR-2）。
 * <p>回放口径（Design Notes）：以候补行 id 作为生命周期键——{@code join} 按 {@code after} JSON 放入，
 * {@code leave}/{@code clear}/{@code promote} 按 {@code before} JSON 的行 id 移出；未知 action 忽略，
 * 被移除的行不在队列时忽略（幂等）。最终按 {@code (cohort, sort_ts, 行 id)} 排序并读时计算 {@code seq}，
 * 与业务排序（规则 12/13）同口径，不信任审计里的事件发生时 seq。
 * <p>只读请求不开事务、不加锁（规则 2/Design Notes）；时间一律 UTC（规则 7），{@code at} 缺省取注入 {@link Clock}。
 * 学生学号/姓名按 {@code actor_id} 批量查 {@code user} 表，用户缺失时字段为 {@code null}，不影响顺序。
 */
@Service
public class WaitlistAuditService {

    private static final String ACTION_JOIN = "join";
    private static final String ACTION_RESIZE = "resize";
    private static final Set<String> REMOVAL_ACTIONS = Set.of("leave", "clear", "promote");

    /** 与 {@code ROW_NUMBER() ORDER BY CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts, id} 同口径。 */
    private static final Comparator<ReplayRow> QUEUE_ORDER =
            Comparator.comparingInt((ReplayRow row) -> "front".equals(row.cohort()) ? 0 : 1)
                    .thenComparing(ReplayRow::sortTs, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(ReplayRow::id);

    private final LectureMapper lectureMapper;
    private final AuditLogMapper auditLogMapper;
    private final UserMapper userMapper;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public WaitlistAuditService(LectureMapper lectureMapper, AuditLogMapper auditLogMapper,
                                UserMapper userMapper, ObjectMapper objectMapper, Clock clock) {
        this.lectureMapper = lectureMapper;
        this.auditLogMapper = auditLogMapper;
        this.userMapper = userMapper;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 还原某讲座在 {@code at} 时点的候补队列；{@code at} 为 {@code null} 时取当前时刻。
     *
     * @throws BizException 讲座不存在 → 404 {@code NOT_FOUND}
     */
    public WaitlistOrderView reconstruct(Long lectureId, Instant at) {
        Lecture lecture = lectureMapper.findById(lectureId);
        if (lecture == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        Instant effectiveAt = at != null ? at : clock.instant();
        List<AuditLog> events = auditLogMapper.findByLectureUpTo(lectureId, effectiveAt);

        Map<Long, ReplayRow> queue = new LinkedHashMap<>();
        for (AuditLog event : events) {
            if (ACTION_JOIN.equals(event.getAction())) {
                ReplayRow row = toJoinRow(event);
                if (row != null) {
                    queue.put(row.id(), row);
                }
            } else if (ACTION_RESIZE.equals(event.getAction())) {
                addResizedRows(event, queue);
            } else if (REMOVAL_ACTIONS.contains(event.getAction())) {
                Long removedId = rowId(event.getBefore());
                if (removedId != null) {
                    queue.remove(removedId);
                }
            }
            // 未知 action（如 cancel）忽略：不影响候补队列。
        }

        List<ReplayRow> ordered = new ArrayList<>(queue.values());
        ordered.sort(QUEUE_ORDER);

        Map<Long, User> users = loadUsers(ordered);
        List<WaitlistOrderEntry> entries = new ArrayList<>(ordered.size());
        int seq = 0;
        for (ReplayRow row : ordered) {
            seq++;
            User user = row.studentId() == null ? null : users.get(row.studentId());
            entries.add(new WaitlistOrderEntry(
                    seq,
                    row.studentId(),
                    user == null ? null : user.getUsername(),
                    user == null ? null : user.getName(),
                    row.cohort(),
                    row.sortTs(),
                    row.joinedAt()));
        }
        return new WaitlistOrderView(lectureId, effectiveAt, entries);
    }

    private Map<Long, User> loadUsers(List<ReplayRow> rows) {
        List<Long> ids = rows.stream()
                .map(ReplayRow::studentId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> byId = new LinkedHashMap<>();
        for (User user : userMapper.findByIds(ids)) {
            byId.put(user.getId(), user);
        }
        return byId;
    }

    private ReplayRow toJoinRow(AuditLog event) {
        JsonNode after = readObject(event.getAfter());
        if (after == null) {
            return null;
        }
        Long id = longField(after, "id");
        if (id == null) {
            return null;
        }
        Long studentId = longField(after, "studentId");
        if (studentId == null) {
            studentId = event.getActorId();
        }
        String cohort = textField(after, "cohort");
        if (cohort == null) {
            cohort = event.getCohort();
        }
        Instant sortTs = instantField(after, "sortTs");
        if (sortTs == null) {
            sortTs = event.getSortTs();
        }
        Instant joinedAt = instantField(after, "joinedAt");
        if (joinedAt == null) {
            joinedAt = event.getCreatedAt();
        }
        return new ReplayRow(id, studentId, cohort, sortTs, joinedAt);
    }

    /**
     * 3-1 缩容回放：{@code resize} 事件 {@code after.moved} 数组即被移入候补队列的行，
     * 按 {@code waitlistEntryId} 作为生命周期键放入队列（与 {@code join} 同口径）；
     * 坏 JSON / 缺行 id 的条目忽略，不影响其余事件回放。
     */
    private void addResizedRows(AuditLog event, Map<Long, ReplayRow> queue) {
        JsonNode after = readObject(event.getAfter());
        if (after == null) {
            return;
        }
        JsonNode moved = after.get("moved");
        if (moved == null || !moved.isArray()) {
            return;
        }
        for (JsonNode item : moved) {
            if (item == null || !item.isObject()) {
                continue;
            }
            Long id = longField(item, "waitlistEntryId");
            if (id == null) {
                continue;
            }
            String cohort = textField(item, "cohort");
            queue.put(id, new ReplayRow(
                    id,
                    longField(item, "studentId"),
                    cohort == null ? "front" : cohort,
                    instantField(item, "sortTs"),
                    instantField(item, "joinedAt")));
        }
    }

    private Long rowId(String snapshot) {
        JsonNode node = readObject(snapshot);
        return node == null ? null : longField(node, "id");
    }

    private JsonNode readObject(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return node != null && node.isObject() ? node : null;
        } catch (JacksonException e) {
            // 坏 JSON（历史/脏数据）按无效事件忽略，避免单条事件让整次只读回放 500。
            return null;
        }
    }

    private static Long longField(JsonNode object, String field) {
        JsonNode node = object.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.canConvertToLong()) {
            return node.asLong();
        }
        return null;
    }

    private static String textField(JsonNode object, String field) {
        JsonNode node = object.get(field);
        return node != null && node.isTextual() ? node.asString() : null;
    }

    private static Instant instantField(JsonNode object, String field) {
        String text = textField(object, field);
        if (text == null) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private record ReplayRow(Long id, Long studentId, String cohort, Instant sortTs, Instant joinedAt) {
    }
}
