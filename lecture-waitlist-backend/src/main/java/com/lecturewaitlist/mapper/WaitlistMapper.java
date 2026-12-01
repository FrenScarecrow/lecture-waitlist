package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.WaitlistEntry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 持久层（规则 1：SQL 只放这里）。候补写行 + 查重 + 读时顺序号（规则 12，不落库）+ 补位取队首/原子消费（2-2）。
 * {@code waitlist_entry} 的增删只经 {@code LectureService.joinWaitlist()}（加入）、
 * {@code LectureService.promoteOne()}（补位原子消费）与 {@code LectureService.cancelRegistration()}
 * （2-3 取消时清理取消者自己的脏候补行）三处合法路径（规则 4/5），其余写路径禁止直接调用；
 * 列表的 {@code waitlisted} 派生属读路径，由 {@code LectureMapper} 直查。
 */
@Mapper
public interface WaitlistMapper {

    int insert(WaitlistEntry entry);

    int countByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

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
}
