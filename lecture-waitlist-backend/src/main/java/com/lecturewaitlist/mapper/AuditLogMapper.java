package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.AuditLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 持久层（规则 1：SQL 只放这里）。关键操作审计写行（2-2 取消/补位审计，append-only）。
 * 审计必须与产生它的业务变更写在同一事务（规则 10）；本 Mapper 只负责 insert。
 */
@Mapper
public interface AuditLogMapper {

    int insert(AuditLog auditLog);
}
