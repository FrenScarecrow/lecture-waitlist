package com.lecturewaitlist.service;

import com.lecturewaitlist.common.BizException;
import com.lecturewaitlist.domain.AuditLogPage;
import com.lecturewaitlist.domain.AuditLogView;
import com.lecturewaitlist.mapper.AuditLogMapper;
import com.lecturewaitlist.mapper.LectureMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 3-3 关键操作日志只读查询（FR-14）：按 {@code id} 倒序游标分页，讲座/动作可选筛选。
 * <p>只读请求不加事务、不加锁（规则 2）；游标分页不用 offset、不 {@code COUNT(*)}，
 * {@code WHERE id < cursor} 在 append-only 表上稳定、新增日志不会造成翻页漂移。
 * {@code limit} 缺省 100、上限 200（越界夹取）；{@code nextCursor} 仅在本页条数等于 {@code limit} 时给出。
 */
@Service
public class AuditLogQueryService {

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 200;

    private final AuditLogMapper auditLogMapper;
    private final LectureMapper lectureMapper;

    public AuditLogQueryService(AuditLogMapper auditLogMapper, LectureMapper lectureMapper) {
        this.auditLogMapper = auditLogMapper;
        this.lectureMapper = lectureMapper;
    }

    /**
     * 取一页关键操作日志。
     *
     * @param lectureId 可选讲座筛选；非空但讲座不存在 → 404 {@code NOT_FOUND}
     * @param action    可选动作筛选，空白视为不筛选；未知动作自然返回空页
     * @param cursor    可选游标（上一页最后一条 id），仅取 {@code id < cursor}
     * @param limit     每页条数，夹取到 [1,200]；缺省值由入口按 {@value #DEFAULT_LIMIT} 传入
     */
    public AuditLogPage list(Long lectureId, String action, Long cursor, Integer limit) {
        if (lectureId != null && lectureMapper.findById(lectureId) == null) {
            throw new BizException("NOT_FOUND", "讲座不存在", HttpStatus.NOT_FOUND);
        }

        String normalizedAction = normalizeAction(action);
        int effectiveLimit = clampLimit(limit);

        List<AuditLogView> items =
                auditLogMapper.findRecent(lectureId, normalizedAction, cursor, effectiveLimit);

        Long nextCursor = null;
        if (items.size() == effectiveLimit) {
            nextCursor = items.get(items.size() - 1).id();
        }
        return new AuditLogPage(items, nextCursor);
    }

    private static String normalizeAction(String action) {
        if (action == null) {
            return null;
        }
        String trimmed = action.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static int clampLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        return Math.min(MAX_LIMIT, Math.max(1, limit));
    }
}
