package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.MyWaitlistItem;
import com.lecturewaitlist.domain.WaitlistEntry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 持久层（规则 1：SQL 只放这里）。候补写行 + 查重 + 读时顺序号（规则 12，不落库）+ 补位取队首/原子消费（2-2）。
 * {@code waitlist_entry} 的增删只经 {@code LectureService.joinWaitlist()}（加入）、
 * {@code LectureService.promoteOne()}（补位原子消费）、{@code LectureService.cancelRegistration()}
 * （2-3 取消时清理取消者自己的脏候补行）、{@code LectureService.leaveWaitlist()}（2-4 主动退出）
 * 与 {@code LectureService.clearExpiredWaitlist()}（2-4 截止清空）这些合法路径（规则 4/5），其余写路径禁止直接调用；
 * 列表的 {@code waitlisted} 派生属读路径，由 {@code LectureMapper} 直查。
 */
@Mapper
public interface WaitlistMapper {

    int insert(WaitlistEntry entry);

    int countByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 3-1 容量调整：锁内派生该讲座当前候补数（规则 6，不落冗余计数列），用于审计快照与响应。
     */
    int countByLecture(@Param("lectureId") Long lectureId);

    /**
     * 读该学生某场讲座的候补行（2-4 退出候补：硬删除前取整行快照写入 {@code audit_log.before}）。
     * 无该行时返回 {@code null}。
     */
    WaitlistEntry findByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 取某场讲座全部候补行（2-4 截止清空：先取快照再删，逐行写通知与审计，还原清空时刻的队列顺序）。
     * 排序键 {@code (cohort, sort_ts, id)} 与 {@link #findSeqNumber} 同口径：{@code front} 数值优先级 0 排最前，
     * {@code id} 兜底并发同时间戳。
     */
    List<WaitlistEntry> findByLectureOrdered(@Param("lectureId") Long lectureId);

    /**
     * 硬删除某场讲座全部候补行并返回影响行数（2-4 截止清空，ADR-004/规则 16）。
     * 影响行数为 0 表示已无可清空行（重复轮次幂等跳过）。
     */
    int deleteByLecture(@Param("lectureId") Long lectureId);

    /**
     * 读时计算该学生在某场讲座候补队列中的顺序号（1 起），不落库（ADR-007/规则 12）。
     * 排序键 {@code (cohort, sort_ts, id)}，{@code front} 数值优先级 0 排最前，{@code id} 兜底并发同时间戳；
     * 无该学生行时返回 {@code null}。
     */
    Integer findSeqNumber(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 取候补队首并 {@code FOR UPDATE} 锁行（2-2 补位，规则 5）。
     * 排序键 {@code (cohort, sort_ts, id)} 与 {@link #findSeqNumber} 一致：{@code front} 数值优先级 0 排最前，
     * {@code id} 兜底并发同时间戳。无候补者返回 {@code null}。
     */
    WaitlistEntry selectHeadForUpdate(@Param("lectureId") Long lectureId);

    /**
     * 硬删除指定候补行并返回影响行数（2-2 补位原子消费，规则 18）。
     * 影响行数为 1 才允许后续 {@code INSERT registration}；为 0 说明已被其他事务消费。
     */
    int deleteByIdAndLecture(@Param("id") Long id, @Param("lectureId") Long lectureId);

    /**
     * 硬删除某学生在某场讲座的候补行并返回影响行数（2-3 孤儿自愈）。
     * 取消报名后清理取消者自己的脏候补行（互斥不变量：同一讲座同一学生不能既报名又候补）；
     * 影响行数 0 表示无脏行，属正常；孤儿清理不写通知/审计。
     */
    int deleteByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 0-3 学生个人中心「我的候补」：按学生 id 查全部候补行，join 讲座信息。
     * {@code seq} 复用 {@link #findSeqNumber} 的 {@code ROW_NUMBER() OVER (PARTITION BY lecture_id
     * ORDER BY CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts, id)} 口径读时计算，不落库（规则 12）；
     * 结果按 {@code l.start_at, seq} 排序，只返回展示字段（不含 studentId）。
     */
    List<MyWaitlistItem> findByStudentId(@Param("studentId") Long studentId);
}
