package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 持久层（规则 1：SQL 只放这里）。按 username（学号/管理员账号）查用户。
 */
@Mapper
public interface UserMapper {

    User findByUsername(String username);
}
