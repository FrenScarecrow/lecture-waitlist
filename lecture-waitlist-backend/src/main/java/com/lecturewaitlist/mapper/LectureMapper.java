package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.AdminLectureOverviewRow;
import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

/**
 * 持久层（规则 1：SQL 只放这里）。写 {@code lecture} 行，useGeneratedKeys 回填 id；
 * 1-2 列表查询用 LEFT JOIN + COUNT 派生余量（规则 6），不落冗余计数列。
 */
@Mapper
public interface LectureMapper {

    int insert(Lecture lecture);

    /**
     * 查未结束（{@code end_at > now}）讲座，余量 = {@code capacity − COUNT(registration)}（规则 6）；
     * {@code registered} 由 {@code MAX(CASE WHEN r.student_id = #{studentId} …)} 派生（1-4 当前学生是否已报名）。
     * {@code status} 由 service 读时派生，SQL 只负责过滤与派生余量/报名标记。
     */
    List<LectureListItem> findNotEndedWithRemaining(@Param("now") Instant now, @Param("studentId") Long studentId);

    /**
     * 写事务第一步锁 {@code lecture} 行（规则 3/17）：{@code SELECT ... FOR UPDATE} 是当前读，
     * 锁行后才允许 COUNT / 查重 / 写报名；返回 null 表示讲座不存在。
     */
    Lecture lockLectureById(Long id);

    /**
     * 3-1 容量调整：在已持有 {@code lecture} 行锁的事务内更新容量，返回影响行数（规则 3/6）。
     */
    int updateCapacity(@Param("id") Long id, @Param("capacity") int capacity);

    /**
     * 2-5 只读查讲座（不加锁、不开事务）：候补顺序审计回放前确认讲座存在。
     * 返回 null 表示讲座不存在。
     */
    Lecture findById(Long id);

    /**
     * 2-4 截止清空扫描（规则 16/ADR-011）：取 {@code reg_deadline < now} 且仍有候补行的讲座 id，
     * {@code ORDER BY reg_deadline, id LIMIT limit}（每轮最多 20 场，超出留待下一轮）。
     * 扫描是普通读、不加锁；每场清空的 {@code FOR UPDATE} 与独立事务在 Service 内完成。
     */
    List<Long> findExpiredWaitlistIds(@Param("now") Instant now, @Param("limit") int limit);

    /**
     * 4-1 管理端讲座总览：查<strong>全部</strong>讲座（含已结束），报名/候补计数读时派生（规则 6，不落计数列），
     * 排序 {@code start_at DESC, id DESC}。只读查询，不加锁、不加事务（规则 2）；{@code status} 由 service 派生。
     */
    List<AdminLectureOverviewRow> findAllWithCounts();
}
