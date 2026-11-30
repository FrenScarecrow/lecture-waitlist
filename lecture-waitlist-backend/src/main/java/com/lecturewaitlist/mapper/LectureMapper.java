package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.Lecture;
import org.apache.ibatis.annotations.Mapper;

/**
 * 持久层（规则 1：SQL 只放这里）。写 {@code lecture} 行，useGeneratedKeys 回填 id。
 */
@Mapper
public interface LectureMapper {

    int insert(Lecture lecture);
}
