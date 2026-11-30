package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.Lecture;
import com.lecturewaitlist.domain.LectureListItem;
import org.apache.ibatis.annotations.Mapper;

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
     * 查未结束（{@code end_at > now}）讲座，余量 = {@code capacity − COUNT(registration)}（规则 6）。
     * {@code status} 由 service 读时派生，SQL 只负责过滤与派生余量。
     */
    List<LectureListItem> findNotEndedWithRemaining(Instant now);

    /**
     * 写事务第一步锁 {@code lecture} 行（规则 3/17）：{@code SELECT ... FOR UPDATE} 是当前读，
     * 锁行后才允许 COUNT / 查重 / 写报名；返回 null 表示讲座不存在。
     */
    Lecture lockLectureById(Long id);
}
