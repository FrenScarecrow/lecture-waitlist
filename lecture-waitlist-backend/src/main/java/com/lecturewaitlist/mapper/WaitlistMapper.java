package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.WaitlistEntry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 持久层（规则 1：SQL 只放这里）。候补写行 + 查重 + 读时顺序号（规则 12，不落库）。
 * {@code waitlist_entry} 的写入只经 {@code LectureService.joinWaitlist()}（规则 4），其余写路径禁止直接调用；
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
}
