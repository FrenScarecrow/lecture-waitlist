package com.lecturewaitlist.mapper;

import com.lecturewaitlist.domain.Registration;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 持久层（规则 1：SQL 只放这里）。报名写行 + 计数。
 * 计数一律 {@code COUNT(*)} 对 {@code capacity} 派生（规则 6），不落冗余计数列。
 */
@Mapper
public interface RegistrationMapper {

    int insert(Registration registration);

    int countByLecture(@Param("lectureId") Long lectureId);

    int countByLectureAndStudent(@Param("lectureId") Long lectureId, @Param("studentId") Long studentId);
}
