package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.MyRegistrationItem;
import com.lecturewaitlist.domain.Registration;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 持久层（规则 1：SQL 只放这里）。报名写行 + 计数。
 * 计数一律 {@code COUNT(*)} 对 {@code capacity} 派生（规则 6），不落冗余计数列。
 */
@Mapper
public interface RegistrationMapper {

    int insert(Registration registration);

    int countByLecture(@Param("lectureId") Long lectureId);

    int countByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 读该学生某场讲座的报名行（2-2 取消审计需在被删前取整行快照写入 {@code audit_log.before}）。
     * 无该行时返回 {@code null}。
     */
    Registration findByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 硬删除该学生某场讲座的报名行（1-4 取消报名，ADR-004），返回影响行数（0 = 未报名）。
     */
    int deleteByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);

    /**
     * 0-3 学生个人中心「我的报名」：按学生 id 查全部报名并 join 讲座信息，
     * 按 {@code l.start_at, l.id} 升序；只返回展示字段（不含 studentId）。
     */
    List<MyRegistrationItem> findByStudentId(@Param("studentId") Long studentId);

    /**
     * 3-2 报名名单导出：按报名时间升序读取该讲座全部报名行（{@code registered_at, id}），
     * 学号/姓名由 {@code user} 表补齐；纯只读，不加锁、不开事务（规则 2）。
     */
    List<Registration> findByLectureOrdered(@Param("lectureId") Long lectureId);

    /**
     * 3-1 缩容：按「后报名者先移出」取最近报名的超员行（{@code registered_at DESC, id DESC}）。
     * 仅在事务已持有 {@code lecture} 行锁时调用；{@code limit} = 超出当前容量的报名人数。
     */
    List<Registration> findLatestByLecture(@Param("lectureId") Long lectureId, @Param("limit") int limit);

    /**
     * 3-1 缩容：硬删除指定报名行（ADR-004），返回影响行数（1 才允许插入对应 {@code front} 候补行）。
     */
    int deleteByIdAndLecture(@Param("id") Long id, @Param("lectureId") Long lectureId);
}
