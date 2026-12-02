package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.Notification;
import com.lecturewaitlist.domain.StudentNotificationView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 持久层（规则 1：SQL 只放这里）。站内通知写行（2-2 补位通知）。
 * 通知必须与产生它的业务变更写在同一事务（ADR-009/规则 10）。
 * 0-3 增加按用户读取、未读计数、归属查询与置已读：数据范围只由会话用户 id 决定。
 */
@Mapper
public interface NotificationMapper {

    int insert(Notification notification);

    /**
     * 0-3 通知列表：只取该用户的通知，按 {@code created_at DESC, id DESC} 倒序。
     */
    List<StudentNotificationView> findByUserId(@Param("userId") Long userId);

    /**
     * 0-3 未读数：读时 {@code COUNT(*)} 派生 {@code is_read = false} 行数，不落冗余列（规则 6 精神）。
     */
    int countUnreadByUserId(@Param("userId") Long userId);

    /**
     * 0-3 归属校验：同时匹配通知 id 与当前用户 id；不匹配返回 {@code null}（不泄露存在性）。
     */
    Notification findByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 0-3 置已读：同时匹配通知 id 与当前用户 id。
     * 调用方不依赖影响行数语义（已读行重复更新是否计为 1 取决于 JDBC 驱动），
     * 幂等性由重复执行后的最终状态保证。
     */
    int markReadByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);
}
