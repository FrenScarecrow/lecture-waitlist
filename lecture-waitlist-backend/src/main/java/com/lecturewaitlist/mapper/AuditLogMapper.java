package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.AuditLog;
import com.lecturewaitlist.domain.AuditLogView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

/**
 * 持久层（规则 1：SQL 只放这里）。关键操作审计写行（2-2 取消/补位审计，append-only）。
 * 审计必须与产生它的业务变更写在同一事务（规则 10）；除 2-5 的只读回放查询外，本 Mapper 只负责 insert。
 */
@Mapper
public interface AuditLogMapper {

    int insert(AuditLog auditLog);

    /**
     * 2-5 候补顺序审计回放：取该讲座 {@code created_at <= at} 的全部审计事件，按自增 {@code id} 升序
     * （同一秒内事件仍按写入顺序保序）。只读、不加锁。
     */
    List<AuditLog> findByLectureUpTo(@Param("lectureId") Long lectureId, @Param("at") Instant at);

    /**
     * 3-3 关键操作日志：按 {@code id} 倒序取一页（游标分页，不用 offset、不 COUNT）。
     * {@code id < cursor} 续页；{@code lectureId}/{@code action} 非空时过滤。
     * 左连接 {@code lecture}/{@code user} 补齐讲座标题与操作人（学号/姓名），缺失为 {@code null}。
     * 只读、不加锁（规则 2）。
     */
    List<AuditLogView> findRecent(@Param("lectureId") Long lectureId, @Param("action") String action,
                                  @Param("cursor") Long cursor, @Param("limit") int limit);
}
