package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.Notification;
import org.apache.ibatis.annotations.Mapper;

/**
 * 持久层（规则 1：SQL 只放这里）。站内通知写行（2-2 补位通知）。
 * 通知必须与产生它的业务变更写在同一事务（ADR-009/规则 10），本 Mapper 只负责 insert。
 */
@Mapper
public interface NotificationMapper {

    int insert(Notification notification);
}
