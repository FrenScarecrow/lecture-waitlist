package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 持久层（规则 1：SQL 只放这里）。按 username（学号/管理员账号）查用户。
 */
@Mapper
public interface UserMapper {

    User findByUsername(String username);

    /**
     * 名额转让：按 id 查用户（补转让人姓名/学号，用于写受让方通知）。
     */
    User findById(@Param("id") Long id);

    /**
     * 2-5 候补顺序审计：按 id 批量查用户，补学号/姓名；{@code ids} 为空时返回空列表。
     */
    List<User> findByIds(@Param("ids") List<Long> ids);
}
